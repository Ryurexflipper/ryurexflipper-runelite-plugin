package com.ryurex.flipper.tracking;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import com.google.gson.reflect.TypeToken;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.LongSupplier;
import javax.inject.Inject;
import javax.inject.Singleton;
import lombok.extern.slf4j.Slf4j;

/**
 * Grand Exchange buy limits you have used, per account and item. The game does not say how much of a limit is left,
 * so this adds up what you bought: the first buy opens a 4 hour window, and what is bought inside it counts against the
 * limit. Buys made on another device or before the plugin ran are not seen. Saved in the plugin folder only.
 */
@Slf4j
@Singleton
public class BuyLimits
{
	private static final String FILE = "buylimits.json";
	public static final long WINDOW_S = 4 * 3600;

	/** Quantity bought in the current window and when that window ends (unix seconds). */
	public static class Used
	{
		public long qty;
		public long resetAt;
	}

	private final Gson gson;
	private final LongSupplier clock;
	private final Map<String, Used> used = new HashMap<>();
	private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
	private StateStore store;

	@Inject
	public BuyLimits(Gson gson)
	{
		this(gson, () -> System.currentTimeMillis() / 1000);
	}

	BuyLimits(Gson gson, LongSupplier clock)
	{
		this.gson = gson;
		this.clock = clock;
	}

	public void addListener(Runnable l)
	{
		listeners.add(l);
	}

	/** Dose variants such as "Prayer potion(3)" share one buy limit, so they share one key. */
	private static final java.util.regex.Pattern DOSE = java.util.regex.Pattern.compile("^(.+)\\((\\d)\\)$");
	private final Map<Integer, String> groups = new java.util.concurrent.ConcurrentHashMap<>();

	/** Tell the limits what an item is called, so dose variants (and only those) are counted together. */
	public void learn(int itemId, String name)
	{
		if (name == null)
		{
			return;
		}
		java.util.regex.Matcher m = DOSE.matcher(name.trim());
		if (m.matches())
		{
			groups.put(itemId, "dose:" + m.group(1).toLowerCase());
		}
	}

	private String key(String account, int itemId)
	{
		return account + "|" + groups.getOrDefault(itemId, String.valueOf(itemId));
	}

	public synchronized void start(StateStore newStore)
	{
		store = newStore;
		used.clear();
		if (newStore == null)
		{
			return;
		}
		try
		{
			String json = newStore.read(FILE);
			Map<String, Used> saved = json == null ? null
				: gson.fromJson(json, new TypeToken<Map<String, Used>>() {}.getType());
			if (saved != null)
			{
				used.putAll(saved);
			}
			prune();
		}
		catch (IOException | JsonSyntaxException e)
		{
			log.warn("Ryurex could not read buy limits: {}", e.getClass().getSimpleName());
		}
	}

	public void onFills(List<Fill> fills)
	{
		boolean changed = false;
		synchronized (this)
		{
			for (Fill f : fills)
			{
				if (!"buy".equals(f.getSide()) || f.isLoginBurst())
				{
					continue;
				}
				String k = key(f.getAccount(), f.getItemId());
				Used u = used.get(k);
				if (u == null || u.resetAt <= f.getTs())
				{
					u = new Used();
					u.resetAt = f.getTs() + WINDOW_S;
					used.put(k, u);
				}
				u.qty += f.getQty();
				changed = true;
			}
			if (changed)
			{
				prune();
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

	/** How much of {@code limit} this account has bought in the open window, or 0 when no window is open. */
	public synchronized long bought(String account, int itemId)
	{
		Used u = used.get(key(account, itemId));
		return u == null || u.resetAt <= clock.getAsLong() ? 0 : u.qty;
	}

	/** Seconds until the window ends, or 0 when none is open. */
	public synchronized long secondsLeft(String account, int itemId)
	{
		Used u = used.get(key(account, itemId));
		long left = u == null ? 0 : u.resetAt - clock.getAsLong();
		return Math.max(0, left);
	}

	/** Remaining quantity, never below 0. A limit of 0 (unknown) gives 0 left only when something was bought. */
	public long remaining(String account, int itemId, long limit)
	{
		return Math.max(0, limit - bought(account, itemId));
	}

	/** "2.5K left, resets in 1h 20m" or empty when nothing is used. */
	public String describe(String account, int itemId, long limit)
	{
		long b = bought(account, itemId);
		if (b <= 0 || account == null || account.isEmpty())
		{
			return "";
		}
		long mins = (secondsLeft(account, itemId) + 59) / 60;
		String reset = mins >= 60 ? (mins / 60) + "h " + (mins % 60) + "m" : mins + "m";
		return limit > 0 ? com.ryurex.flipper.ui.Fmt.gp(Math.max(0, limit - b)) + " left, resets in " + reset
			: com.ryurex.flipper.ui.Fmt.gp(b) + " bought, resets in " + reset;
	}

	private void prune()
	{
		long now = clock.getAsLong();
		used.values().removeIf(u -> u.resetAt <= now);
	}

	private void save()
	{
		if (store == null)
		{
			return;
		}
		try
		{
			store.write(FILE, gson.toJson(new HashMap<>(used)));
		}
		catch (IOException e)
		{
			log.warn("Ryurex could not save buy limits: {}", e.getClass().getSimpleName());
		}
	}
}
