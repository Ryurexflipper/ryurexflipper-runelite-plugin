package com.ryurex.flipper.tracking;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import lombok.extern.slf4j.Slf4j;

/**
 * Recipe flips you combined yourself: a sell offer of a recipe output joined with the buy offers of its inputs
 * (like Flipping Utilities' "Recipe flip +"). Each offer can only be used up once across all recipe flips, so a
 * buy offer that went fully into earlier recipe flips shows as "Fully consumed". Kept on this computer in
 * {@code recipe-flips.json}; owned by {@link RecipeBook}, which loads it with its own store.
 */
@Slf4j
public class RecipeFlipLog
{
	private static final String FILE = "recipe-flips.json";

	/** How many items of one offer went into a recipe flip. */
	public static class Use
	{
		/** {@link #key(TradeLog.Trade)} of the offer. */
		public String offer = "";
		public int itemId;
		public int qty;
		public long price;
		public long ts;
	}

	/** One recipe flip: what went in, what came out, and any extra gold you spent (for example a farming fee). */
	public static class Flip
	{
		public String id = "";
		public String account = "";
		public String recipeKey = "";
		public String label = "";
		public List<Use> inputs = new ArrayList<>();
		public List<Use> outputs = new ArrayList<>();
		public long extraGp;
		public long ts;

		public long cost()
		{
			long c = extraGp;
			for (Use u : inputs)
			{
				c += u.price * u.qty;
			}
			return c;
		}

		/** Gold received for the outputs after the 2% GE tax. */
		public long revenue()
		{
			long r = 0;
			for (Use u : outputs)
			{
				r += (u.price - SessionLog.tax(u.itemId, u.price)) * u.qty;
			}
			return r;
		}

		public long profit()
		{
			return revenue() - cost();
		}

		public int outputQty()
		{
			int n = 0;
			for (Use u : outputs)
			{
				n += u.qty;
			}
			return n;
		}
	}

	private final Gson gson;
	private final List<Flip> flips = new ArrayList<>();
	private StateStore store;

	public RecipeFlipLog(Gson gson)
	{
		this.gson = gson;
	}

	/** Stable key of one offer in the trade log (trades have no id of their own). */
	public static String key(TradeLog.Trade t)
	{
		return t.account + "|" + t.itemId + "|" + (t.buy ? "b" : "s") + "|" + t.ts + "|" + t.qty + "|" + t.price;
	}

	synchronized void load(StateStore newStore)
	{
		store = newStore;
		flips.clear();
		if (newStore == null)
		{
			return;
		}
		try
		{
			String json = newStore.read(FILE);
			Flip[] saved = json == null ? null : gson.fromJson(json, Flip[].class);
			if (saved != null)
			{
				for (Flip f : saved)
				{
					if (f != null && !f.id.isEmpty())
					{
						flips.add(f);
					}
				}
			}
		}
		catch (IOException | JsonSyntaxException e)
		{
			log.warn("Ryurex could not read recipe flips: {}", e.getClass().getSimpleName());
		}
	}

	/** Items of this offer already used in recipe flips, leaving out {@code exceptId} (the flip being edited). */
	public synchronized int used(String offer, String exceptId)
	{
		int n = 0;
		for (Flip f : flips)
		{
			if (f.id.equals(exceptId))
			{
				continue;
			}
			for (Use u : f.inputs)
			{
				n += u.offer.equals(offer) ? u.qty : 0;
			}
			for (Use u : f.outputs)
			{
				n += u.offer.equals(offer) ? u.qty : 0;
			}
		}
		return n;
	}

	public int used(String offer)
	{
		return used(offer, "");
	}

	/** Adds a recipe flip. Quantities are capped at what is still free in each offer; empty uses are dropped. */
	public synchronized Flip add(Flip f)
	{
		f.inputs.removeIf(u -> u.qty <= 0);
		f.outputs.removeIf(u -> u.qty <= 0);
		if (f.outputs.isEmpty())
		{
			return null;
		}
		if (f.id.isEmpty())
		{
			f.id = Long.toString(System.nanoTime(), 36) + "-" + f.outputs.get(0).itemId;
		}
		flips.add(0, f);
		flips.sort((a, b) -> Long.compare(b.ts, a.ts));
		save();
		return f;
	}

	public synchronized boolean delete(String id)
	{
		boolean gone = flips.removeIf(f -> f.id.equals(id));
		if (gone)
		{
			save();
		}
		return gone;
	}

	/** Newest first; every account when {@code account} is null. */
	public synchronized List<Flip> all(String account)
	{
		List<Flip> out = new ArrayList<>();
		for (Flip f : flips)
		{
			if (account == null || Objects.equals(account, f.account))
			{
				out.add(f);
			}
		}
		return out;
	}

	/** True when this item was bought and every one of those buy offers went into recipe flips. */
	public synchronized boolean consumedItem(int itemId, List<TradeLog.Trade> trades)
	{
		boolean any = false;
		for (TradeLog.Trade t : trades)
		{
			if (t.buy && t.itemId == itemId)
			{
				any = true;
				if (used(key(t)) < t.qty)
				{
					return false;
				}
			}
		}
		return any;
	}

	private void save()
	{
		if (store == null)
		{
			return;
		}
		try
		{
			store.write(FILE, gson.toJson(flips));
		}
		catch (IOException e)
		{
			log.warn("Ryurex could not save recipe flips: {}", e.getClass().getSimpleName());
		}
	}
}
