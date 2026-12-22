package com.ryurex.flipper.tracking;

import com.ryurex.flipper.RyurexFlipperConfig;
import com.ryurex.flipper.api.RyurexApiClient;
import com.ryurex.flipper.auth.AuthService;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import javax.inject.Inject;
import javax.inject.Singleton;
import lombok.extern.slf4j.Slf4j;

/**
 * Lets the desktop app (or the website) send an item to this plugin: it asks the Ryurex server every 5 s while the
 * Grand Exchange window is open (every 30 s otherwise) whether an item was sent and, if so, hands it to the plugin to
 * show in the Item tab. It only reads one small answer and sends nothing about the game.
 */
@Slf4j
@Singleton
public class OpenItemSync
{
	/** Poll interval while the Grand Exchange window is open. */
	private static final long POLL_S = 5;
	/** Poll interval while it is closed. */
	private static final long CLOSED_POLL_S = 30;

	/** Server answer: {"item": {"item_id": 123, "name": "..."} } or {"item": null}. */
	static class Reply
	{
		Item item;
	}

	static class Item
	{
		int item_id;
		String name;
	}

	private final RyurexApiClient api;
	private final RyurexFlipperConfig config;
	private final AuthService auth;
	private final ScheduledExecutorService executor;
	private ScheduledFuture<?> timer;
	private volatile boolean busy;
	private volatile boolean geOpen;
	private volatile long lastPollMs;

	@Inject
	public OpenItemSync(RyurexApiClient api, RyurexFlipperConfig config, AuthService auth, ScheduledExecutorService executor)
	{
		this.api = api;
		this.config = config;
		this.auth = auth;
		this.executor = executor;
	}

	public synchronized void start(BiConsumer<Integer, String> onItem)
	{
		stop();
		timer = executor.scheduleWithFixedDelay(() -> poll(onItem), POLL_S, POLL_S, TimeUnit.SECONDS);
	}

	public synchronized void stop()
	{
		if (timer != null)
		{
			timer.cancel(false);
			timer = null;
		}
	}

	/** Set from the plugin's WidgetLoaded/WidgetClosed events: true while the Grand Exchange window is open. */
	public void setGeOpen(boolean open)
	{
		geOpen = open;
	}

	private void poll(BiConsumer<Integer, String> onItem)
	{
		if (busy || !config.syncEnabled() || !auth.getState().isConnected())
		{
			return;
		}
		if (!geOpen && System.currentTimeMillis() - lastPollMs < CLOSED_POLL_S * 1000L)
		{
			return;
		}
		busy = true;
		lastPollMs = System.currentTimeMillis();
		api.get("api/v1/plugin/open-item", Reply.class, r ->
		{
			busy = false;
			if (!r.isOk() || r.getValue() == null || r.getValue().item == null || r.getValue().item.item_id <= 0)
			{
				return;
			}
			Item it = r.getValue().item;
			log.debug("Ryurex: item {} sent from the desktop app", it.item_id);
			onItem.accept(it.item_id, it.name == null ? "" : it.name);
		});
	}
}
