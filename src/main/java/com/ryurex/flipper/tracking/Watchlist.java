package com.ryurex.flipper.tracking;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.inject.Inject;
import javax.inject.Singleton;
import lombok.extern.slf4j.Slf4j;

/** Items saved to look at later, with the prices they had when saved. Kept in the plugin folder only. */
@Slf4j
@Singleton
public class Watchlist
{
	private static final String FILE = "watchlist.json";

	/** One saved item. */
	public static class Entry
	{
		public int id;
		public String name = "";
		public long buyAtAdd;
		public long sellAtAdd;
		/** Unix seconds. */
		public long addedAt;
		/** Unix seconds of the last change here or on another device; the newest change wins when devices sync. */
		public long updated;
		/** Removed, but remembered so the removal reaches your other devices. Never shown. */
		public boolean deleted;
	}

	private final Gson gson;
	private final List<Entry> entries = new ArrayList<>();
	private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
	private StateStore store;

	@Inject
	public Watchlist(Gson gson)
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
		entries.clear();
		if (newStore == null)
		{
			return;
		}
		try
		{
			String json = newStore.read(FILE);
			Entry[] saved = json == null ? null : gson.fromJson(json, Entry[].class);
			if (saved != null)
			{
				for (Entry e : saved)
				{
					if (e != null && e.id > 0)
					{
						if (e.updated == 0)
						{
							e.updated = e.addedAt;      // saved by an older version
						}
						entries.add(e);
					}
				}
			}
		}
		catch (IOException | JsonSyntaxException e)
		{
			log.warn("Ryurex could not read the watchlist: {}", e.getClass().getSimpleName());
		}
	}

	public synchronized boolean contains(int id)
	{
		for (Entry e : entries)
		{
			if (e.id == id && !e.deleted)
			{
				return true;
			}
		}
		return false;
	}

	/** What is shown: removed items are left out. */
	public synchronized List<Entry> snapshot()
	{
		List<Entry> out = new ArrayList<>();
		for (Entry e : entries)
		{
			if (!e.deleted)
			{
				out.add(e);
			}
		}
		return out;
	}

	/** Everything including removals, for syncing. */
	public synchronized List<Entry> everything()
	{
		return new ArrayList<>(entries);
	}

	/**
	 * Takes the newest version of each item from another device. Returns true when anything here changed.
	 * An item changed on both sides keeps the later change.
	 */
	public boolean merge(List<Entry> remote)
	{
		boolean changed = false;
		synchronized (this)
		{
			for (Entry r : remote)
			{
				if (r == null || r.id <= 0)
				{
					continue;
				}
				Entry mine = null;
				for (Entry e : entries)
				{
					if (e.id == r.id)
					{
						mine = e;
						break;
					}
				}
				if (mine == null)
				{
					entries.add(r);
					changed = true;
				}
				else if (r.updated > mine.updated)
				{
					entries.set(entries.indexOf(mine), r);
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

	public void add(int id, String name, long buy, long sell)
	{
		synchronized (this)
		{
			if (id <= 0 || contains(id))
			{
				return;
			}
			entries.removeIf(old -> old.id == id);          // a removed copy is replaced by the new one
			Entry e = new Entry();
			e.id = id;
			e.name = name == null ? "" : name;
			e.buyAtAdd = buy;
			e.sellAtAdd = sell;
			e.addedAt = System.currentTimeMillis() / 1000;
			e.updated = e.addedAt;
			entries.add(0, e);
			save();
		}
		fire();
	}

	public void remove(int id)
	{
		synchronized (this)
		{
			for (Entry e : entries)
			{
				if (e.id == id && !e.deleted)
				{
					e.deleted = true;
					e.updated = System.currentTimeMillis() / 1000;
				}
			}
			save();
		}
		fire();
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
			store.write(FILE, gson.toJson(entries));
		}
		catch (IOException e)
		{
			log.warn("Ryurex could not save the watchlist: {}", e.getClass().getSimpleName());
		}
	}
}
