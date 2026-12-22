package com.ryurex.flipper.tracking;

import com.ryurex.flipper.RyurexFlipperConfig;
import com.ryurex.flipper.api.RyurexApiClient;
import com.ryurex.flipper.api.WorldContext;
import com.ryurex.flipper.auth.AuthService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import javax.inject.Inject;
import javax.inject.Singleton;
import lombok.extern.slf4j.Slf4j;

/**
 * Sends the current Grand Exchange slots (item, price, how much filled) to your Ryurex account so the desktop
 * slot advisor can read them. It follows the "Send my GE offers" option: nothing leaves the computer when that is off.
 * Changes are batched for a few seconds and an unchanged picture is never sent twice.
 */
@Slf4j
@Singleton
public class SlotSync
{
	private static final long DELAY_S = 3;

	private final RyurexApiClient api;
	private final RyurexFlipperConfig config;
	private final AuthService auth;
	private final SlotBoard board;
	private final AccountBook accounts;
	private final ScheduledExecutorService executor;
	private final Map<Integer, String> names = new ConcurrentHashMap<>();
	private ScheduledFuture<?> pending;
	private volatile String lastSent = "";

	@Inject
	public SlotSync(RyurexApiClient api, RyurexFlipperConfig config, AuthService auth, SlotBoard board,
		AccountBook accounts, ScheduledExecutorService executor)
	{
		this.api = api;
		this.config = config;
		this.auth = auth;
		this.board = board;
		this.accounts = accounts;
		this.executor = executor;
	}

	/** Item names for the advisor's display; call on the client thread when a slot changes. */
	public void learn(int itemId, String name)
	{
		if (itemId > 0 && name != null && !name.isEmpty())
		{
			names.put(itemId, name);
		}
	}

	private boolean enabled()
	{
		return config.syncEnabled() && config.sendOffers() && auth.getState().isConnected();
	}

	/** Something may have changed: send soon, unless a send is already waiting. Cheap to call often. */
	public synchronized void touch()
	{
		if (!enabled() || (pending != null && !pending.isDone()))
		{
			return;
		}
		pending = executor.schedule(this::send, DELAY_S, TimeUnit.SECONDS);
	}

	public synchronized void stop()
	{
		if (pending != null)
		{
			pending.cancel(false);
			pending = null;
		}
	}

	private void send()
	{
		if (!enabled())
		{
			return;
		}
		long now = System.currentTimeMillis() / 1000;
		List<Map<String, Object>> slots = new ArrayList<>();
		for (int i = 0; i < SlotBoard.SLOTS; i++)
		{
			OfferSnapshot o = board.get(i);
			if (o == null || o.getItemId() <= 0 || o.getState() == null)
			{
				continue;
			}
			Map<String, Object> s = new LinkedHashMap<>();
			s.put("slot", i);
			s.put("item_id", o.getItemId());
			s.put("state", o.getState().name());
			s.put("price", o.getPrice());
			s.put("qty_sold", o.getQuantitySold());
			s.put("total_qty", o.getTotalQuantity());
			s.put("updated_at", now - board.idleMinutes(i) * 60);
			s.put("name", names.getOrDefault(o.getItemId(), ""));
			slots.add(s);
		}
		String account = accounts.current().isEmpty() ? "default" : accounts.current();
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("account", account);
		body.put("world", WorldContext.world());
		body.put("slots", slots);
		// the idle-minute field moves with the clock; compare the parts that matter
		StringBuilder sig = new StringBuilder(account).append(WorldContext.world());
		for (Map<String, Object> s : slots)
		{
			sig.append('|').append(s.get("slot")).append(s.get("item_id")).append(s.get("state")).append(s.get("price"))
				.append(s.get("qty_sold")).append(s.get("total_qty"));
		}
		String signature = sig.toString();
		if (signature.equals(lastSent))
		{
			return;
		}
		api.post("api/v1/plugin/slots", body, Object.class, r ->
		{
			if (r.isOk())
			{
				lastSent = signature;
				log.debug("Ryurex slots sent: {}", slots.size());
			}
		});
	}
}
