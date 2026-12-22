package com.ryurex.flipper.tracking;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.inject.Inject;
import javax.inject.Singleton;
import lombok.extern.slf4j.Slf4j;

/** Completed flips seen by this client (a sell matched to what you paid), newest first. Saved locally. */
@Slf4j
@Singleton
public class FlipLog
{
	/** Old single file for every account; read once for migration, then left as an empty list. */
	private static final String LEGACY_FILE = "flips.json";
	/** List of the account ids that have a file, so they can all be found again at start. */
	private static final String INDEX_FILE = "flips-accounts.json";
	/** The developer simulator writes flips with no account; they get their own file name. */
	private static final String DEV_ID = "dev";
	private static final int KEEP = 1000;

	/** One matched flip. */
	public static class Flip
	{
		public String account = "";
		public int itemId;
		public int qty;
		public long buy;
		public long sell;
		public long profit;
		public long ts;
		/** True once the server has this flip (uploaded by Sync now, or already paired from uploaded fills). */
		public boolean sent;
		/** True for a recipe flip you combined: buy is the cost per output and {@link #inputs} were used up. */
		public boolean recipe;
		/** True for a flip made from a sell you added by hand in Settings. */
		public boolean manual;
		/** Recipe flip only: item id and quantity of each input. */
		public java.util.List<int[]> inputs;
	}

	/** Adds a recipe flip in place of the plugin's own estimate for that sale; it is uploaded on the next sync. */
	public void upsertRecipe(String account, int itemId, int qty, long buyEach, long sellEach, long profit, long ts,
		java.util.List<int[]> inputs)
	{
		synchronized (this)
		{
			String acc = account == null ? "" : account;
			flips.removeIf(x -> x.itemId == itemId && java.util.Objects.equals(x.account, acc) && Math.abs(x.ts - ts) < 600);
			Flip f = new Flip();
			f.account = acc;
			f.itemId = itemId;
			f.qty = qty;
			f.buy = buyEach;
			f.sell = sellEach;
			f.profit = profit;
			f.ts = ts;
			f.recipe = true;
			f.inputs = new java.util.ArrayList<>(inputs);
			flips.add(f);
			flips.sort((a, b) -> Long.compare(b.ts, a.ts));
		}
		flush();
	}

	private final Gson gson;
	private final List<Flip> flips = new ArrayList<>();
	private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
	private final Map<Integer, String> names = new ConcurrentHashMap<>();
	private StateStore store;
	/** Set when the old shared file was read, so the next save also empties it. */
	private boolean migrate;

	@Inject
	public FlipLog(Gson gson)
	{
		this.gson = gson;
	}

	public void addListener(Runnable l)
	{
		listeners.add(l);
	}

	private static final String DELETED_FILE = "recipe-flips-deleted.json";
	/** Uploaded recipe flips you deleted; the next sync removes them from the server. */
	private final List<Flip> deletedRecipes = new ArrayList<>();

	public synchronized List<Flip> deletedRecipes()
	{
		return new ArrayList<>(deletedRecipes);
	}

	public void markDeletedSent(List<Flip> done)
	{
		synchronized (this)
		{
			deletedRecipes.removeAll(done);
			saveDeleted();
		}
	}

	private void saveDeleted()
	{
		if (store == null)
		{
			return;
		}
		try
		{
			store.write(DELETED_FILE, gson.toJson(deletedRecipes));
		}
		catch (IOException e)
		{
			log.warn("Ryurex could not save deleted recipe flips: {}", e.getClass().getSimpleName());
		}
	}

	public synchronized void start(StateStore newStore)
	{
		store = newStore;
		flips.clear();
		deletedRecipes.clear();
		if (newStore != null)
		{
			try
			{
				String del = newStore.read(DELETED_FILE);
				Flip[] saved = del == null ? null : gson.fromJson(del, Flip[].class);
				if (saved != null)
				{
					deletedRecipes.addAll(java.util.Arrays.asList(saved));
				}
			}
			catch (IOException | JsonSyntaxException e)
			{
				log.warn("Ryurex could not read deleted recipe flips: {}", e.getClass().getSimpleName());
			}
		}
		migrate = false;
		if (newStore == null)
		{
			return;
		}
		try
		{
			java.util.Set<String> ids = new java.util.LinkedHashSet<>();
			String index = newStore.read(INDEX_FILE);
			String[] listed = index == null ? null : gson.fromJson(index, String[].class);
			if (listed != null)
			{
				ids.addAll(java.util.Arrays.asList(listed));
			}
			for (String id : ids)
			{
				load(newStore.read(fileFor(id)));
			}
			// first start after the upgrade: pick up the old shared file and spread it over the account files
			String legacy = newStore.read(LEGACY_FILE);
			if (legacy != null && !legacy.trim().isEmpty() && !"[]".equals(legacy.trim()))
			{
				load(legacy);
				migrate = true;
			}
			flips.sort((x, y) -> Long.compare(y.ts, x.ts));
		}
		catch (IOException | JsonSyntaxException e)
		{
			log.warn("Ryurex could not read flips: {}", e.getClass().getSimpleName());
		}
	}

	private void load(String json)
	{
		Flip[] saved = json == null ? null : gson.fromJson(json, Flip[].class);
		if (saved == null)
		{
			return;
		}
		for (Flip f : saved)
		{
			if (f != null && f.itemId > 0 && !flips.contains(f) && !duplicate(f))
			{
				flips.add(f);
			}
		}
	}

	private boolean duplicate(Flip f)
	{
		for (Flip x : flips)
		{
			if (x.itemId == f.itemId && x.ts == f.ts && x.qty == f.qty && x.buy == f.buy && x.sell == f.sell
				&& java.util.Objects.equals(x.account, f.account))
			{
				return true;
			}
		}
		return false;
	}

	/** File name for one account's flips; ids are made safe for a file name. */
	static String fileFor(String account)
	{
		String id = account == null || account.isEmpty() ? DEV_ID : account.replaceAll("[^A-Za-z0-9_-]", "_");
		return "flips-" + id + ".json";
	}

	/** Remember an item's name, learned from prices already loaded. */
	public void learn(int id, String name)
	{
		if (id > 0 && name != null && !name.isEmpty())
		{
			names.put(id, name);
		}
	}

	public String name(int id)
	{
		String n = names.get(id);
		return n == null ? "Item " + id : n;
	}

	public boolean knowsName(int id)
	{
		return names.containsKey(id);
	}

	public synchronized void record(String account, int itemId, int qty, long buyEach, long sellEach, long profit, long ts)
	{
		Flip f = new Flip();
		f.account = account == null ? "" : account;
		f.itemId = itemId;
		f.qty = qty;
		f.buy = buyEach;
		f.sell = sellEach;
		f.profit = profit;
		f.ts = ts;
		flips.add(0, f);
		// keep the newest KEEP flips of THIS account; another account's history is never pushed out
		int seen = 0;
		for (int i = 0; i < flips.size(); i++)
		{
			if (java.util.Objects.equals(flips.get(i).account, f.account) && ++seen > KEEP)
			{
				flips.remove(i--);
			}
		}
	}

	/** Adds a flip found in the game's trade history unless a flip of that item is already there at about that time. */
	/** Removes the flip of this item and account sold within 10 minutes of {@code ts} (a deleted recipe flip). */
	/** Records a flip from a sell you added by hand; it is tagged Manual here and on the server. */
	public void recordManual(String account, int itemId, int qty, long buyEach, long sellEach, long profit, long ts)
	{
		synchronized (this)
		{
			record(account, itemId, qty, buyEach, sellEach, profit, ts);
			flips.get(0).manual = true;
		}
		flush();
	}

	/** True when a flip of this item and account is logged within 10 minutes of {@code ts}. */
	public synchronized boolean hasFlipNear(String account, int itemId, long ts)
	{
		String acc = account == null ? "" : account;
		for (Flip x : flips)
		{
			if (x.itemId == itemId && java.util.Objects.equals(x.account, acc) && Math.abs(x.ts - ts) < 600)
			{
				return true;
			}
		}
		return false;
	}

	public void removeNear(String account, int itemId, long ts)
	{
		boolean gone = false;
		synchronized (this)
		{
			String acc = account == null ? "" : account;
			for (java.util.Iterator<Flip> it = flips.iterator(); it.hasNext(); )
			{
				Flip x = it.next();
				if (x.itemId == itemId && java.util.Objects.equals(x.account, acc) && Math.abs(x.ts - ts) < 600)
				{
					it.remove();
					gone = true;
					if (x.recipe && x.sent)
					{
						// the server has it: remove it there on the next sync
						deletedRecipes.add(x);
						saveDeleted();
					}
				}
			}
		}
		if (gone)
		{
			flush();
		}
	}

	public void recordIfNew(String account, int itemId, int qty, long buyEach, long sellEach, long profit, long ts)
	{
		synchronized (this)
		{
			for (Flip x : flips)
			{
				if (x.itemId == itemId && java.util.Objects.equals(x.account, account == null ? "" : account)
					&& Math.abs(x.ts - ts) < 600)
				{
					return;
				}
			}
			Flip f = new Flip();
			f.account = account == null ? "" : account;
			f.itemId = itemId;
			f.qty = qty;
			f.buy = buyEach;
			f.sell = sellEach;
			f.profit = profit;
			f.ts = ts;
			f.sent = true;   // history imports stay on this computer
			flips.add(f);
			flips.sort((a, b) -> Long.compare(b.ts, a.ts));
		}
		flush();
	}

	/** Real flips (not the developer simulator, which has no account) that were never confirmed by the server. */
	public synchronized List<Flip> unsent(int max)
	{
		List<Flip> out = new ArrayList<>();
		for (Flip f : flips)
		{
			if (!f.sent && f.account != null && !f.account.isEmpty() && f.itemId > 0 && f.qty > 0 && f.buy > 0 && f.sell > 0)
			{
				out.add(f);
				if (out.size() >= max)
				{
					break;
				}
			}
		}
		return out;
	}

	public void markSent(List<Flip> done)
	{
		synchronized (this)
		{
			for (Flip f : done)
			{
				f.sent = true;
			}
		}
		flush();
	}

	/** Save and tell listeners; called once per batch of fills. */
	public void flush()
	{
		synchronized (this)
		{
			if (store != null)
			{
				try
				{
					java.util.Map<String, List<Flip>> byAccount = new java.util.LinkedHashMap<>();
					for (Flip f : flips)
					{
						byAccount.computeIfAbsent(f.account == null ? "" : f.account, k -> new ArrayList<>()).add(f);
					}
					for (java.util.Map.Entry<String, List<Flip>> e : byAccount.entrySet())
					{
						store.write(fileFor(e.getKey()), gson.toJson(e.getValue()));
					}
					store.write(INDEX_FILE, gson.toJson(new ArrayList<>(byAccount.keySet())));
					if (migrate)
					{
						store.write(LEGACY_FILE, "[]");
						migrate = false;
					}
				}
				catch (IOException e)
				{
					log.warn("Ryurex could not save flips: {}", e.getClass().getSimpleName());
				}
			}
		}
		for (Runnable l : listeners)
		{
			l.run();
		}
	}

	/** Newest flips of one account, or of all accounts when {@code account} is null. */
	public synchronized List<Flip> recent(int max, String account)
	{
		return recent(max, account, 0);
	}

	/** Newest first, only flips at or after {@code sinceTs} (0 = no limit). */
	public synchronized List<Flip> recent(int max, String account, long sinceTs)
	{
		List<Flip> out = new ArrayList<>();
		for (Flip f : flips)
		{
			if ((account == null || account.equals(f.account)) && f.ts >= sinceTs)
			{
				out.add(f);
				if (out.size() >= max)
				{
					break;
				}
			}
		}
		return out;
	}

	public synchronized int size(String account)
	{
		return size(account, 0);
	}

	public synchronized int size(String account, long sinceTs)
	{
		int n = 0;
		for (Flip f : flips)
		{
			if ((account == null || account.equals(f.account)) && f.ts >= sinceTs)
			{
				n++;
			}
		}
		return n;
	}

	/** Remove one flip from the list (it does not change the session totals). */
	public void delete(Flip flip)
	{
		synchronized (this)
		{
			flips.remove(flip);
		}
		flush();
	}
}
