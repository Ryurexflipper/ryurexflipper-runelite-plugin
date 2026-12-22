package com.ryurex.flipper.tracking;

import com.ryurex.flipper.RyurexFlipperConfig;
import com.ryurex.flipper.api.MarketPage;
import com.ryurex.flipper.api.MarketRow;
import com.ryurex.flipper.api.RyurexApiClient;
import com.ryurex.flipper.auth.AuthService;
import com.ryurex.flipper.ui.Fmt;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.inject.Inject;
import javax.inject.Singleton;
import net.runelite.client.Notifier;

/** Checks the alert prices once a minute (while linked and sync is on) and raises a RuneLite notification. */
@Singleton
public class AlertWatcher
{
	private final AlertBook book;
	private final RyurexApiClient api;
	private final AuthService auth;
	private final RyurexFlipperConfig config;
	private final Notifier notifier;
	private boolean inFlight;

	@Inject
	public AlertWatcher(AlertBook book, RyurexApiClient api, AuthService auth, RyurexFlipperConfig config, Notifier notifier)
	{
		this.book = book;
		this.api = api;
		this.auth = auth;
		this.config = config;
		this.notifier = notifier;
	}

	/** Called by the plugin's timer. Network is async; nothing here blocks. */
	public void check()
	{
		if (!config.syncEnabled() || !auth.getState().isConnected())
		{
			return;
		}
		List<AlertBook.Alert> all = book.snapshot();
		if (all.isEmpty())
		{
			return;
		}
		synchronized (this)
		{
			if (inFlight)
			{
				return;
			}
			inFlight = true;
		}
		StringBuilder ids = new StringBuilder();
		for (AlertBook.Alert a : all)
		{
			ids.append(ids.length() == 0 ? "" : ",").append(a.id);
		}
		Map<String, String> q = new LinkedHashMap<>();
		q.put("ids", ids.toString());
		q.put("limit", "100");
		api.get("api/v1/plugin/market", q, "", MarketPage.class, r ->
		{
			synchronized (this)
			{
				inFlight = false;
			}
			if (!r.isOk())
			{
				return;
			}
			Map<Integer, MarketRow> prices = new HashMap<>();
			for (MarketRow row : r.getValue().getRows())
			{
				prices.put(row.getId(), row);
			}
			for (AlertBook.Alert a : book.due(prices))
			{
				MarketRow m = prices.get(a.id);
				notifier.notify("Ryurex alert: " + a.name + " " + a.describe() + " (buy " + Fmt.gp(m.getBuy())
					+ ", sell " + Fmt.gp(m.getSell()) + ")");
			}
		});
	}
}
