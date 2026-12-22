package com.ryurex.flipper.tracking;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.inject.Inject;
import javax.inject.Singleton;
import lombok.extern.slf4j.Slf4j;

/**
 * Local flipping sessions that last as long as you like. Every fill is added to the current session; profit is
 * worked out per item from the average price you paid, after the 2% Grand Exchange tax. Saved in the plugin
 * folder, never sent anywhere. A session starts over after a long quiet gap or when you press "New session".
 */
@Slf4j
@Singleton
public class SessionLog
{
	private static final String FILE = "sessions.json";
	/** A new session starts when the last fill is older than this. */
	static final long IDLE_GAP_S = 3 * 3600;
	private static final int KEEP = 200;

	/** One session's totals. Open positions let a later sell find the price paid. */
	public static class Session
	{
		public long start;
		public long last;
		public long spent;
		public long received;
		public long profit;
		/** Cost of the buys that sells were matched to, so ROI divides by what was really used. */
		public long matchedCost;
		public long taxPaid;
		public int trades;
		public int flips;
		/** itemId -> {qty held, total cost}. */
		public Map<Integer, long[]> held = new HashMap<>();
		/** Profit per item id, to find the best earner. */
		public Map<Integer, Long> byItem = new HashMap<>();
	}

	/** One account's open session and its past ones. */
	public static class Acct
	{
		public Session current = new Session();
		public List<Session> history = new ArrayList<>();
	}

	private static final class Saved
	{
		Map<String, Acct> accounts = new HashMap<>();
		// older single-account files
		Session current;
		List<Session> history;
	}

	private final Gson gson;
	private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
	private final Map<String, Acct> accounts = new HashMap<>();
	private StateStore store;

	private final FlipLog flipLog;

	@Inject
	public SessionLog(Gson gson, FlipLog flipLog)
	{
		this.gson = gson;
		this.flipLog = flipLog;
	}

	public SessionLog(Gson gson)
	{
		this(gson, null);
	}

	public void addListener(Runnable l)
	{
		listeners.add(l);
	}

	public synchronized void start(StateStore newStore)
	{
		store = newStore;
		accounts.clear();
		if (newStore == null)
		{
			return;
		}
		try
		{
			String json = newStore.read(FILE);
			Saved s = json == null ? null : gson.fromJson(json, Saved.class);
			if (s != null)
			{
				if (s.accounts != null)
				{
					accounts.putAll(s.accounts);
				}
				if (s.current != null && accounts.isEmpty())
				{
					// a file from before accounts were tracked separately
					Acct old = new Acct();
					old.current = s.current;
					old.history = s.history == null ? new ArrayList<>() : s.history;
					accounts.put("earlier", old);
				}
			}
		}
		catch (IOException | JsonSyntaxException e)
		{
			log.warn("Ryurex could not read sessions: {}", e.getClass().getSimpleName());
		}
	}

	/** GE tax per item for this item at this sale price, after exemptions. See {@link GeTaxRules}. */
	public static long tax(int itemId, long price)
	{
		return GeTaxRules.taxPerItem(itemId, price);
	}

	/** Average price you paid for the stock of this item you still hold (this session), or 0 when none is known. */
	public synchronized long heldCost(String account, int itemId)
	{
		Acct a = accounts.get(account);
		long[] pos = a == null ? null : a.current.held.get(itemId);
		return pos == null || pos[0] <= 0 ? 0 : pos[1] / pos[0];
	}

	public void onFills(List<Fill> fills)
	{
		if (fills.isEmpty())
		{
			return;
		}
		synchronized (this)
		{
			for (Fill f : fills)
			{
				add(accounts.computeIfAbsent(f.getAccount(), k -> new Acct()), f);
			}
			save();
		}
		if (flipLog != null)
		{
			flipLog.flush();
		}
		for (Runnable l : listeners)
		{
			l.run();
		}
	}

	private void add(Acct a, Fill f)
	{
		Session current = a.current;
		if (current.trades > 0 && f.getTs() - current.last > IDLE_GAP_S)
		{
			rollOver(a);
			current = a.current;
		}
		if (current.start == 0)
		{
			current.start = f.getTs();
		}
		current.last = f.getTs();
		current.trades++;
		long[] pos = current.held.computeIfAbsent(f.getItemId(), k -> new long[2]);
		if ("buy".equals(f.getSide()))
		{
			long cost = f.getPrice() * f.getQty();
			current.spent += cost;
			pos[0] += f.getQty();
			pos[1] += cost;
			return;
		}
		long net = (f.getPrice() - tax(f.getItemId(), f.getPrice())) * f.getQty();
		current.received += net;
		current.taxPaid += tax(f.getItemId(), f.getPrice()) * f.getQty();
		long matched = Math.min(f.getQty(), pos[0]);
		if (matched > 0)
		{
			long cost = pos[1] * matched / pos[0];
			long gain = (f.getPrice() - tax(f.getItemId(), f.getPrice())) * matched - cost;
			pos[0] -= matched;
			pos[1] -= cost;
			current.profit += gain;
			current.matchedCost += cost;
			current.flips++;
			current.byItem.merge(f.getItemId(), gain, Long::sum);
			if (flipLog != null)
			{
				flipLog.record(f.getAccount(), f.getItemId(), (int) matched, cost / matched, f.getPrice(), gain, f.getTs());
			}
		}
	}

	private void rollOver(Acct a)
	{
		a.history.add(0, a.current);
		while (a.history.size() > KEEP)
		{
			a.history.remove(a.history.size() - 1);
		}
		Session next = new Session();
		// stock you still hold carries over, so a later sell still finds its cost
		next.held.putAll(a.current.held);
		a.current = next;
	}

	/** Close the open session of one account, or of every account when {@code account} is null. */
	public void newSession(String account)
	{
		synchronized (this)
		{
			for (java.util.Map.Entry<String, Acct> e : accounts.entrySet())
			{
				if ((account == null || account.equals(e.getKey())) && e.getValue().current.trades > 0)
				{
					rollOver(e.getValue());
				}
			}
			save();
		}
		for (Runnable l : listeners)
		{
			l.run();
		}
	}

	/** Account ids that have any trades, for the account picker. */
	public synchronized List<String> accountIds()
	{
		return new ArrayList<>(accounts.keySet());
	}

	/** The open session of one account, or the open sessions of all accounts added together when null. */
	public synchronized Session current(String account)
	{
		if (account != null)
		{
			Acct a = accounts.get(account);
			return gsonCopy(a == null ? new Session() : a.current);
		}
		Session sum = new Session();
		for (Acct a : accounts.values())
		{
			Session c = a.current;
			if (c.trades == 0)
			{
				continue;
			}
			sum.start = sum.start == 0 ? c.start : Math.min(sum.start, c.start);
			sum.last = Math.max(sum.last, c.last);
			sum.spent += c.spent;
			sum.received += c.received;
			sum.profit += c.profit;
			sum.matchedCost += c.matchedCost;
			sum.taxPaid += c.taxPaid;
			sum.trades += c.trades;
			sum.flips += c.flips;
		}
		return sum;
	}

	/** {profit, flips, sessions} over every saved session of one account, or of all when null. */
	public synchronized long[] allTime(String account)
	{
		long profit = 0;
		long flips = 0;
		long sessions = 0;
		for (java.util.Map.Entry<String, Acct> e : accounts.entrySet())
		{
			if (account != null && !account.equals(e.getKey()))
			{
				continue;
			}
			Acct a = e.getValue();
			profit += a.current.profit;
			flips += a.current.flips;
			sessions += (a.current.trades > 0 ? 1 : 0) + a.history.size();
			for (Session h : a.history)
			{
				profit += h.profit;
				flips += h.flips;
			}
		}
		return new long[]{profit, flips, sessions};
	}

	private Session gsonCopy(Session s)
	{
		return gson.fromJson(gson.toJson(s), Session.class);
	}

	private void save()
	{
		if (store == null)
		{
			return;
		}
		try
		{
			Saved out = new Saved();
			out.accounts = accounts;
			store.write(FILE, gson.toJson(out));
		}
		catch (IOException e)
		{
			log.warn("Ryurex could not save sessions: {}", e.getClass().getSimpleName());
		}
	}
}
