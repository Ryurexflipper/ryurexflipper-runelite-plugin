package com.ryurex.flipper.tracking;

import com.ryurex.flipper.RyurexFlipperConfig;
import com.ryurex.flipper.api.RyurexApiClient;
import com.ryurex.flipper.auth.AuthService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import javax.inject.Inject;
import javax.inject.Singleton;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;

/**
 * Keeps your watchlist and price alerts the same on every device that uses your Ryurex account: this plugin, the
 * desktop app and the website. Each item carries the time it last changed and the newest change wins; a removal is
 * sent as a marker so it reaches the other devices too. It follows the "Sync with Ryurex" option, so nothing leaves
 * the computer when that is off. Changes are sent a few seconds after they are made, and the server's copy is
 * pulled whenever the plugin's heartbeat or the Sync now button asks.
 */
@Slf4j
@Singleton
public class ListSync
{
	private static final long DELAY_S = 3;
	private static final String PATH = "api/v1/plugin/lists";

	private final RyurexApiClient api;
	private final RyurexFlipperConfig config;
	private final AuthService auth;
	private final Watchlist watchlist;
	private final AlertBook alerts;
	private final ScheduledExecutorService executor;
	private final Favorites favorites;
	private ScheduledFuture<?> pending;
	private volatile String lastSig = "";

	/** Shape of the server's lists: one row type serves both. */
	@Getter
	static class Row
	{
		int id;
		String name = "";
		long updated;
		boolean deleted;
		long buy;
		long sell;
		long added;
		String kind = "";
		long value;
	}

	/** The server's reply. */
	@Getter
	static class Lists
	{
		List<Row> watch = new ArrayList<>();
		List<Row> alerts = new ArrayList<>();
	}

	@Inject
	public ListSync(RyurexApiClient api, RyurexFlipperConfig config, AuthService auth, Watchlist watchlist,
		AlertBook alerts, ScheduledExecutorService executor, Favorites favorites)
	{
		this.favorites = favorites;
		this.api = api;
		this.config = config;
		this.auth = auth;
		this.watchlist = watchlist;
		this.alerts = alerts;
		this.executor = executor;
		watchlist.addListener(this::touch);
		alerts.addListener(this::touch);
	}

	private boolean enabled()
	{
		return config.syncEnabled() && auth.getState().isConnected();
	}

	/** Something changed here: send soon. Does nothing while a send is already waiting. */
	public synchronized void touch()
	{
		if (!enabled() || (pending != null && !pending.isDone()))
		{
			return;
		}
		pending = executor.schedule(() -> sync(s ->
		{
		}), DELAY_S, TimeUnit.SECONDS);
	}

	public synchronized void stop()
	{
		if (pending != null)
		{
			pending.cancel(false);
			pending = null;
		}
	}

	/** Sends this device's lists, takes the merged answer. The summary goes to {@code done} (any thread). */
	public void sync(Consumer<String> done)
	{
		if (!enabled())
		{
			done.accept("lists not synced (sync is off)");
			return;
		}
		Map<String, Object> body = new LinkedHashMap<>();
		List<Map<String, Object>> w = new ArrayList<>();
		for (Watchlist.Entry e : watchlist.everything())
		{
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("id", e.id);
			m.put("name", e.name);
			m.put("buy", e.buyAtAdd);
			m.put("sell", e.sellAtAdd);
			m.put("added", e.addedAt);
			m.put("updated", e.updated);
			m.put("deleted", e.deleted);
			w.add(m);
		}
		List<Map<String, Object>> a = new ArrayList<>();
		for (AlertBook.Alert e : alerts.everything())
		{
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("id", e.id);
			m.put("name", e.name);
			m.put("kind", e.kind);
			m.put("value", e.value);
			m.put("updated", e.updated);
			m.put("deleted", e.deleted);
			a.add(m);
		}
		body.put("watch", w);
		body.put("alerts", a);
		api.post(PATH, body, Lists.class, r ->
		{
			if (!r.isOk() || r.getValue() == null)
			{
				done.accept("lists not synced");
				return;
			}
			boolean wc = watchlist.merge(toWatch(r.getValue().watch));
			boolean ac = alerts.merge(toAlerts(r.getValue().alerts));
			int liveW = watchlist.snapshot().size();
			int liveA = alerts.snapshot().size();
			log.debug("Ryurex lists synced: {} watched, {} alerts", liveW, liveA);
			String summary = liveW + " watched, " + liveA + " alerts" + (wc || ac ? " (updated from your account)" : "");
			favorites.refresh(() -> done.accept(summary));
		});
	}

	private static List<Watchlist.Entry> toWatch(List<Row> rows)
	{
		List<Watchlist.Entry> out = new ArrayList<>();
		for (Row r : rows == null ? new ArrayList<Row>() : rows)
		{
			Watchlist.Entry e = new Watchlist.Entry();
			e.id = r.id;
			e.name = r.name == null ? "" : r.name;
			e.buyAtAdd = r.buy;
			e.sellAtAdd = r.sell;
			e.addedAt = r.added;
			e.updated = r.updated;
			e.deleted = r.deleted;
			out.add(e);
		}
		return out;
	}

	private static List<AlertBook.Alert> toAlerts(List<Row> rows)
	{
		List<AlertBook.Alert> out = new ArrayList<>();
		for (Row r : rows == null ? new ArrayList<Row>() : rows)
		{
			AlertBook.Alert e = new AlertBook.Alert();
			e.id = r.id;
			e.name = r.name == null ? "" : r.name;
			e.kind = r.kind == null || r.kind.isEmpty() ? AlertBook.BUY_BELOW : r.kind;
			e.value = r.value;
			e.updated = r.updated;
			e.deleted = r.deleted;
			out.add(e);
		}
		return out;
	}
}
