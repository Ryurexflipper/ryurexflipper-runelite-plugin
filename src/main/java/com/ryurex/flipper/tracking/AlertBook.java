package com.ryurex.flipper.tracking;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import com.ryurex.flipper.api.MarketRow;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.inject.Inject;
import javax.inject.Singleton;
import lombok.extern.slf4j.Slf4j;

/** Price alerts on single items, kept in the plugin folder. An alert fires once, then waits until re-armed. */
@Slf4j
@Singleton
public class AlertBook
{
	private static final String FILE = "alerts.json";
	public static final String BUY_BELOW = "buy_below";
	public static final String SELL_ABOVE = "sell_above";
	public static final String MARGIN_ABOVE = "margin_above";

	/** One alert rule. */
	public static class Alert
	{
		public int id;
		public String name = "";
		public String kind = BUY_BELOW;
		public long value;
		/** True once it has fired; it stays quiet until re-armed. */
		public boolean fired;
		/** Unix seconds of the last change here or on another device; the newest change wins when devices sync. */
		public long updated;
		/** Removed, but remembered so the removal reaches your other devices. Never shown or checked. */
		public boolean deleted;

		public String describe()
		{
			String v = com.ryurex.flipper.ui.Fmt.gp(value);
			switch (kind)
			{
				case SELL_ABOVE:
					return "sell price rises to " + v;
				case MARGIN_ABOVE:
					return "margin after tax reaches " + v;
				default:
					return "buy price falls to " + v;
			}
		}
	}

	private final Gson gson;
	private final List<Alert> alerts = new ArrayList<>();
	private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
	private StateStore store;

	@Inject
	public AlertBook(Gson gson)
	{
		this.gson = gson;
	}

	public void addListener(Runnable l)
	{
		listeners.add(l);
	}

	public synchronized void start(StateStore newStore)
	{
		store = newStore;
		alerts.clear();
		if (newStore == null)
		{
			return;
		}
		try
		{
			String json = newStore.read(FILE);
			Alert[] saved = json == null ? null : gson.fromJson(json, Alert[].class);
			if (saved != null)
			{
				for (Alert a : saved)
				{
					if (a != null && a.id > 0 && (a.value > 0 || a.deleted))
					{
						alerts.add(a);
					}
				}
			}
		}
		catch (IOException | JsonSyntaxException e)
		{
			log.warn("Ryurex could not read alerts: {}", e.getClass().getSimpleName());
		}
	}

	/** What is shown and checked: removed alerts are left out. */
	public synchronized List<Alert> snapshot()
	{
		List<Alert> out = new ArrayList<>();
		for (Alert a : alerts)
		{
			if (!a.deleted)
			{
				out.add(a);
			}
		}
		return out;
	}

	/** Everything including removals, for syncing. */
	public synchronized List<Alert> everything()
	{
		return new ArrayList<>(alerts);
	}

	/** Takes the newest version of each alert from another device. Returns true when anything here changed. */
	public boolean merge(List<Alert> remote)
	{
		boolean changed = false;
		synchronized (this)
		{
			for (Alert r : remote)
			{
				if (r == null || r.id <= 0)
				{
					continue;
				}
				Alert mine = null;
				for (Alert a : alerts)
				{
					if (a.id == r.id)
					{
						mine = a;
						break;
					}
				}
				if (mine == null)
				{
					alerts.add(r);
					changed = true;
				}
				else if (r.updated > mine.updated)
				{
					r.fired = mine.fired && !r.deleted && r.kind.equals(mine.kind) && r.value == mine.value;
					alerts.set(alerts.indexOf(mine), r);
					changed = true;
				}
			}
			if (changed)
			{
				save();
			}
		}
		if (changed)
		{
			fire();
		}
		return changed;
	}

	public synchronized Alert forItem(int id)
	{
		for (Alert a : alerts)
		{
			if (a.id == id && !a.deleted)
			{
				return a;
			}
		}
		return null;
	}

	/** One alert per item: setting a new one replaces the old. */
	public void set(int id, String name, String kind, long value)
	{
		synchronized (this)
		{
			alerts.removeIf(a -> a.id == id);
			Alert a = new Alert();
			a.id = id;
			a.name = name == null ? "" : name;
			a.kind = kind;
			a.value = value;
			a.updated = System.currentTimeMillis() / 1000;
			alerts.add(a);
			save();
		}
		fire();
	}

	public void remove(int id)
	{
		synchronized (this)
		{
			for (Alert a : alerts)
			{
				if (a.id == id && !a.deleted)
				{
					a.deleted = true;
					a.updated = System.currentTimeMillis() / 1000;
				}
			}
			save();
		}
		fire();
	}

	/** Alerts whose condition holds in these prices and that have not fired yet; marks them fired. */
	public List<Alert> due(Map<Integer, MarketRow> prices)
	{
		List<Alert> hit = new ArrayList<>();
		synchronized (this)
		{
			for (Alert a : alerts)
			{
				MarketRow m = a.deleted ? null : prices.get(a.id);
				if (m == null)
				{
					continue;
				}
				boolean met = holds(a, m);
				if (met && !a.fired)
				{
					a.fired = true;
					hit.add(a);
				}
				else if (!met && a.fired)
				{
					// condition cleared, so the next crossing alerts again
					a.fired = false;
				}
			}
			if (!hit.isEmpty())
			{
				save();
			}
		}
		if (!hit.isEmpty())
		{
			fire();
		}
		return hit;
	}

	static boolean holds(Alert a, MarketRow m)
	{
		switch (a.kind)
		{
			case SELL_ABOVE:
				return m.getSell() >= a.value;
			case MARGIN_ABOVE:
				return m.getMarginNet() >= a.value;
			default:
				return m.getBuy() > 0 && m.getBuy() <= a.value;
		}
	}

	private void fire()
	{
		for (Runnable l : listeners)
		{
			l.run();
		}
	}

	private void save()
	{
		if (store == null)
		{
			return;
		}
		try
		{
			store.write(FILE, gson.toJson(alerts));
		}
		catch (IOException e)
		{
			log.warn("Ryurex could not save alerts: {}", e.getClass().getSimpleName());
		}
	}
}
