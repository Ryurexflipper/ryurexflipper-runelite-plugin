package com.ryurex.flipper.tracking;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.inject.Inject;
import javax.inject.Singleton;
import lombok.extern.slf4j.Slf4j;

/**
 * Every buy and sell the plugin has seen, newest first, so the Item tab can list all earlier trades of one item.
 * Kept on this computer only; the newest {@link #KEEP} trades are remembered.
 */
@Slf4j
@Singleton
public class TradeLog
{
	private static final String FILE = "trades.json";
	static final int KEEP = 5000;

	/** One buy or sell. Public fields so Gson can store it. */
	public static class Trade
	{
		public String account = "";
		public int itemId;
		public boolean buy;
		public int qty;
		public long price;
		public long ts;
		/** True when this came from RuneLite's own trade history, not from a live fill. */
		public boolean imported;
		/** Original time in milliseconds for imported records (their key). */
		public long ms;
		/** True for a trade you added by hand in Settings. */
		public boolean manual;
	}

	/** Average cost of what you still hold per item, from the game's trade history. Not saved: rebuilt on import. */
	private final Map<String, Map<Integer, Long>> heldByAccount = new java.util.concurrent.ConcurrentHashMap<>();

	private final Gson gson;
	private final List<Trade> trades = new ArrayList<>();
	private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
	private StateStore store;

	@Inject
	public TradeLog(Gson gson)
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
		trades.clear();
		if (newStore == null)
		{
			return;
		}
		try
		{
			String json = newStore.read(FILE);
			Trade[] saved = json == null ? null : gson.fromJson(json, Trade[].class);
			if (saved != null)
			{
				for (Trade t : saved)
				{
					if (t != null && t.itemId > 0)
					{
						trades.add(t);
					}
				}
			}
		}
		catch (IOException | JsonSyntaxException e)
		{
			log.warn("Ryurex could not read trades: {}", e.getClass().getSimpleName());
		}
	}

	/** Fill listener: adds the new fills. Login replays are skipped, they happened before tracking. */
	public void onFills(List<Fill> fills)
	{
		boolean changed = false;
		synchronized (this)
		{
			for (Fill f : fills)
			{
				if (f.isLoginBurst() || f.getQty() <= 0)
				{
					continue;
				}
				Trade t = new Trade();
				t.account = f.getAccount() == null ? "" : f.getAccount();
				t.itemId = f.getItemId();
				t.buy = "buy".equals(f.getSide());
				t.qty = f.getQty();
				t.price = f.getPrice();
				t.ts = f.getTs();
				trades.add(0, t);
				changed = true;
			}
			while (trades.size() > KEEP)
			{
				trades.remove(trades.size() - 1);
			}
			if (changed)
			{
				save();
			}
		}
		if (changed)
		{
			for (Runnable l : listeners)
			{
				l.run();
			}
		}
	}

	public synchronized boolean hasImported(String account, int itemId, boolean buy, int qty, long price, long ms)
	{
		for (Trade t : trades)
		{
			// quantity is not part of the key: an import may store only the part live fills did not cover
			if (t.imported && t.ms == ms && t.itemId == itemId && t.buy == buy && t.price == price
				&& Objects.equals(account, t.account))
			{
				return true;
			}
		}
		return false;
	}

	/** Items of one side that live fills already recorded in a time range (unix seconds). */
	public synchronized long liveQty(String account, int itemId, boolean buy, long fromTs, long toTs)
	{
		long sum = 0;
		for (Trade t : trades)
		{
			if (!t.imported && t.itemId == itemId && t.buy == buy && t.ts >= fromTs && t.ts <= toTs
				&& Objects.equals(account, t.account))
			{
				sum += t.qty;
			}
		}
		return sum;
	}

	public void addImported(String account, int itemId, boolean buy, int qty, long price, long ms)
	{
		Trade t = new Trade();
		t.account = account == null ? "" : account;
		t.itemId = itemId;
		t.buy = buy;
		t.qty = qty;
		t.price = price;
		t.ts = ms / 1000;
		t.ms = ms;
		t.imported = true;
		synchronized (this)
		{
			// keep newest first by time, whatever order they are added in
			int at = 0;
			while (at < trades.size() && trades.get(at).ts > t.ts)
			{
				at++;
			}
			trades.add(at, t);
			while (trades.size() > KEEP)
			{
				trades.remove(trades.size() - 1);
			}
			save();
		}
		for (Runnable l : listeners)
		{
			l.run();
		}
	}

	/**
	 * Adds a trade you entered by hand (a fallback when the plugin and the game's history both missed it). A manual
	 * buy also sets what you paid for the stock you hold, so later sells are priced with it.
	 */
	public Trade addManual(String account, int itemId, boolean buy, int qty, long price, long ts)
	{
		Trade t = new Trade();
		t.account = account == null ? "" : account;
		t.itemId = itemId;
		t.buy = buy;
		t.qty = qty;
		t.price = price;
		t.ts = ts;
		t.manual = true;
		synchronized (this)
		{
			int at = 0;
			while (at < trades.size() && trades.get(at).ts > t.ts)
			{
				at++;
			}
			trades.add(at, t);
			save();
		}
		for (Runnable l : listeners)
		{
			l.run();
		}
		return t;
	}

	/** Removes one trade (the same object from {@link #all} or {@link #forItem}). */
	public void delete(Trade t)
	{
		boolean gone;
		synchronized (this)
		{
			gone = trades.remove(t);
			if (gone)
			{
				save();
			}
		}
		if (gone)
		{
			for (Runnable l : listeners)
			{
				l.run();
			}
		}
	}

	public void setHeldCost(String account, Map<Integer, Long> held)
	{
		heldByAccount.put(account == null ? "" : account, held);
	}

	/** Average price of the stock you still hold of this item (from the game's history), or 0. */
	public long heldCost(String account, int itemId)
	{
		synchronized (this)
		{
			// a buy price you set by hand wins over what the history import worked out
			for (Trade t : trades)
			{
				if (t.manual && t.buy && t.itemId == itemId && Objects.equals(t.account, account == null ? "" : account))
				{
					return t.price;
				}
			}
		}
		Map<Integer, Long> m = heldByAccount.get(account == null ? "" : account);
		Long v = m == null ? null : m.get(itemId);
		return v == null ? 0 : v;
	}

	/** Newest trades of one item, across accounts when {@code account} is null. */
	public synchronized List<Trade> forItem(int itemId, String account, int max)
	{
		List<Trade> out = new ArrayList<>();
		for (Trade t : trades)
		{
			if (t.itemId == itemId && (account == null || Objects.equals(account, t.account)))
			{
				out.add(t);
				if (out.size() >= max)
				{
					break;
				}
			}
		}
		return out;
	}

	/** Newest trades of all items, across accounts when {@code account} is null. */
	public synchronized List<Trade> all(String account, int max)
	{
		List<Trade> out = new ArrayList<>();
		for (Trade t : trades)
		{
			if (account == null || Objects.equals(account, t.account))
			{
				out.add(t);
				if (out.size() >= max)
				{
					break;
				}
			}
		}
		return out;
	}

	private void save()
	{
		if (store == null)
		{
			return;
		}
		try
		{
			store.write(FILE, gson.toJson(trades));
		}
		catch (IOException e)
		{
			log.warn("Ryurex could not save trades: {}", e.getClass().getSimpleName());
		}
	}
}
