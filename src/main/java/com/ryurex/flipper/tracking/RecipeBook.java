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

/**
 * Recipes and conversions you chose to follow (potion decanting, sapling growing, crafting, herblore...).
 * Every Grand Exchange fill of one of their items is added up: gold spent on inputs, gold received (after tax)
 * for outputs. Net is cash in minus cash out, so stock you still hold shows as a cost until you sell it.
 */
@Slf4j
@Singleton
public class RecipeBook
{
	private static final String FILE = "recipes.json";

	/** One item of a recipe. */
	public static class Part
	{
		public int id;
		public String name = "";
		public int qty = 1;
	}

	/** One tracked recipe with its running totals. */
	public static class Recipe
	{
		public String key = "";
		public String label = "";
		public List<Part> inputs = new ArrayList<>();
		public List<Part> outputs = new ArrayList<>();
		public long spent;
		public long received;
		public long boughtIn;
		public long soldOut;
		public long since;
		/** True when the plugin registered this recipe itself because your trades matched it. */
		public boolean auto;

		public long net()
		{
			return received - spent;
		}

		/** True when {@code id} is one of the items this recipe makes. */
		public boolean makes(int id)
		{
			for (Part p : outputs)
			{
				if (p.id == id && id > 0)
				{
					return true;
				}
			}
			return false;
		}

		/** What one output item cost you so far (inputs bought, spread over the outputs they make), 0 when unknown. */
		public long costPerOutput()
		{
			long in = 0;
			for (Part p : inputs)
			{
				in += Math.max(1, p.qty);
			}
			long out = 0;
			for (Part p : outputs)
			{
				out += Math.max(1, p.qty);
			}
			if (in <= 0 || boughtIn <= 0 || spent <= 0)
			{
				return 0;
			}
			long units = boughtIn * out / in;
			return units <= 0 ? 0 : spent / units;
		}

		/** Whole conversions' worth of outputs sold. */
		public long runsSold()
		{
			long per = 0;
			for (Part p : outputs)
			{
				per += Math.max(1, p.qty);
			}
			return per == 0 ? 0 : soldOut / per;
		}
	}

	private final Gson gson;
	private final List<Recipe> recipes = new ArrayList<>();
	private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
	private StateStore store;
	private volatile FlipLog flipLog;
	private volatile TradeLog tradeLog;
	/** Every known recipe (from the Intel menus). A sale of one of their outputs, after buying the inputs, registers it. */
	private volatile List<Recipe> catalog = new ArrayList<>();
	private final RecipeFlipLog recipeFlips;

	/** Recipe flips you combined yourself with "Recipe flip +". */
	public RecipeFlipLog recipeFlips()
	{
		return recipeFlips;
	}

	/** Every recipe (followed or from the Intel catalog) that makes {@code itemId}, one per key. */
	public List<Recipe> recipesMaking(int itemId)
	{
		List<Recipe> out = new ArrayList<>();
		java.util.Set<String> keys = new java.util.HashSet<>();
		List<Recipe> pool = new ArrayList<>(snapshot());
		pool.addAll(catalog);
		for (Recipe r : pool)
		{
			if (r.makes(itemId) && !r.inputs.isEmpty() && keys.add(r.key))
			{
				out.add(r);
			}
		}
		return out;
	}

	/**
	 * Saves a recipe flip you combined, follows its recipe if needed, and puts it in Your flips (replacing the
	 * estimate the plugin made on its own for that sale) so Tracking totals count it once.
	 */
	public RecipeFlipLog.Flip combine(Recipe recipe, RecipeFlipLog.Flip f)
	{
		RecipeFlipLog.Flip saved = recipeFlips.add(f);
		if (saved == null)
		{
			return null;
		}
		if (!tracking(recipe.key))
		{
			track(recipe.key, recipe.label, recipe.inputs, recipe.outputs);
		}
		FlipLog log = flipLog;
		RecipeFlipLog.Use out = saved.outputs.get(0);
		int qty = saved.outputQty();
		if (log != null && qty > 0)
		{
			java.util.Map<Integer, Integer> used = new java.util.LinkedHashMap<>();
			for (RecipeFlipLog.Use u : saved.inputs)
			{
				used.merge(u.itemId, u.qty, Integer::sum);
			}
			List<int[]> inputs = new ArrayList<>();
			used.forEach((id, n) -> inputs.add(new int[]{id, n}));
			log.upsertRecipe(saved.account, out.itemId, qty, Math.max(1, saved.cost() / qty), out.price, saved.profit(), out.ts, inputs);
		}
		fire();
		return saved;
	}

	public void deleteRecipeFlip(String id)
	{
		RecipeFlipLog.Flip gone = null;
		for (RecipeFlipLog.Flip f : recipeFlips.all(null))
		{
			gone = f.id.equals(id) ? f : gone;
		}
		if (recipeFlips.delete(id))
		{
			FlipLog log = flipLog;
			if (log != null && gone != null && !gone.outputs.isEmpty())
			{
				log.removeNear(gone.account, gone.outputs.get(0).itemId, gone.outputs.get(0).ts);
			}
			fire();
		}
	}

	public void setTradeLog(TradeLog log)
	{
		this.tradeLog = log;
	}

	public void setCatalog(List<Recipe> candidates)
	{
		this.catalog = new ArrayList<>(candidates);
		autoDetect();
	}

	/**
	 * Registers every catalog recipe whose output you sold and whose inputs you bought (all of them), counting
	 * the matching trades from the trade log. Safe to call often; recipes already followed are skipped.
	 */
	public void autoDetect()
	{
		TradeLog trades = tradeLog;
		if (trades == null || catalog.isEmpty())
		{
			return;
		}
		List<TradeLog.Trade> all = trades.all(null, 5000);
		boolean added = false;
		for (Recipe c : catalog)
		{
			if (c.key.isEmpty() || c.inputs.isEmpty() || c.outputs.isEmpty())
			{
				continue;
			}
			Recipe r = adopt(c, all);
			if (r != null)
			{
				synchronized (this)
				{
					Recipe have = find(c.key);
					if (have == null)
					{
						recipes.add(r);
					}
					else if (have.spent == 0 && have.soldOut == 0)
					{
						// followed before the trades were seen (or they came from the history import): fill it in
						have.spent = r.spent;
						have.boughtIn = r.boughtIn;
						have.received = r.received;
						have.soldOut = r.soldOut;
						have.since = Math.min(have.since, r.since);
					}
					else
					{
						continue;
					}
					save();
					added = true;
				}
				recordAdoptedFlips(r, all);
			}
		}
		if (added)
		{
			fire();
		}
	}

	private synchronized Recipe find(String key)
	{
		for (Recipe r : recipes)
		{
			if (r.key.equals(key))
			{
				return r;
			}
		}
		return null;
	}

	/** Each sale of an output becomes a flip priced with what the inputs cost per output (skipped if already there). */
	private void recordAdoptedFlips(Recipe r, List<TradeLog.Trade> all)
	{
		FlipLog log = flipLog;
		long cost = r.costPerOutput();
		if (log == null || cost <= 0)
		{
			return;
		}
		for (TradeLog.Trade t : all)
		{
			if (!t.buy && r.makes(t.itemId))
			{
				long tax = SessionLog.tax(t.itemId, t.price);
				log.recordIfNew(t.account, t.itemId, t.qty, cost, t.price, (t.price - tax - cost) * t.qty, t.ts);
			}
		}
		log.flush();
	}

	private static Recipe adopt(Recipe c, List<TradeLog.Trade> all)
	{
		boolean soldOutput = false;
		boolean[] boughtInput = new boolean[c.inputs.size()];
		Recipe r = new Recipe();
		r.key = c.key;
		r.label = c.label;
		r.inputs = new ArrayList<>(c.inputs);
		r.outputs = new ArrayList<>(c.outputs);
		r.auto = true;
		r.since = Long.MAX_VALUE;
		for (TradeLog.Trade t : all)
		{
			if (t.buy)
			{
				for (int i = 0; i < c.inputs.size(); i++)
				{
					if (c.inputs.get(i).id == t.itemId && t.itemId > 0)
					{
						boughtInput[i] = true;
						r.spent += t.price * t.qty;
						r.boughtIn += t.qty;
						r.since = Math.min(r.since, t.ts);
					}
				}
			}
			else if (has(c.outputs, t.itemId))
			{
				soldOutput = true;
				r.received += (t.price - SessionLog.tax(t.itemId, t.price)) * t.qty;
				r.soldOut += t.qty;
			}
		}
		for (boolean b : boughtInput)
		{
			if (!b)
			{
				return null;
			}
		}
		if (!soldOutput)
		{
			return null;
		}
		if (r.since == Long.MAX_VALUE)
		{
			r.since = System.currentTimeMillis() / 1000;
		}
		return r;
	}

	/** Lets a sold recipe output show up in Your Flips, priced with what the inputs cost. */
	public void setFlipLog(FlipLog log)
	{
		this.flipLog = log;
	}

	@Inject
	public RecipeBook(Gson gson)
	{
		this.gson = gson;
		this.recipeFlips = new RecipeFlipLog(gson);
	}

	public void addListener(Runnable l)
	{
		listeners.add(l);
	}

	public void start(StateStore newStore)
	{
		load(newStore);
		fire();
		autoDetect();
	}

	private synchronized void load(StateStore newStore)
	{
		store = newStore;
		recipes.clear();
		recipeFlips.load(newStore);
		if (newStore == null)
		{
			return;
		}
		try
		{
			String json = newStore.read(FILE);
			Recipe[] saved = json == null ? null : gson.fromJson(json, Recipe[].class);
			if (saved != null)
			{
				for (Recipe r : saved)
				{
					if (r != null && !r.key.isEmpty())
					{
						recipes.add(r);
					}
				}
			}
		}
		catch (IOException | JsonSyntaxException e)
		{
			log.warn("Ryurex could not read recipes: {}", e.getClass().getSimpleName());
		}
	}

	/** True when {@code itemId} is an input of a recipe whose output you have sold at least once. */
	public synchronized boolean usedUp(int itemId)
	{
		TradeLog trades = tradeLog;
		if (trades != null && recipeFlips.consumedItem(itemId, trades.forItem(itemId, null, 500)))
		{
			return true;
		}
		for (Recipe r : recipes)
		{
			if (r.soldOut > 0 && has(r.inputs, itemId))
			{
				return true;
			}
		}
		return false;
	}

	public synchronized List<Recipe> snapshot()
	{
		return new ArrayList<>(recipes);
	}

	public synchronized boolean tracking(String key)
	{
		for (Recipe r : recipes)
		{
			if (r.key.equals(key))
			{
				return true;
			}
		}
		return false;
	}

	public void track(String key, String label, List<Part> inputs, List<Part> outputs)
	{
		synchronized (this)
		{
			if (key.isEmpty() || tracking(key))
			{
				return;
			}
			Recipe r = new Recipe();
			r.key = key;
			r.label = label;
			r.inputs = new ArrayList<>(inputs);
			r.outputs = new ArrayList<>(outputs);
			r.since = System.currentTimeMillis() / 1000;
			recipes.add(r);
			save();
		}
		fire();
	}

	public void untrack(String key)
	{
		synchronized (this)
		{
			recipes.removeIf(r -> r.key.equals(key));
			save();
		}
		fire();
	}

	private boolean recordOutputFlip(Recipe r, Fill f)
	{
		FlipLog log = flipLog;
		long cost = r.costPerOutput();
		if (log == null || cost <= 0)
		{
			return false;
		}
		long tax = SessionLog.tax(f.getItemId(), f.getPrice());
		log.record(f.getAccount(), f.getItemId(), f.getQty(), cost, f.getPrice(), (f.getPrice() - tax - cost) * f.getQty(), f.getTs());
		return true;
	}

	/** Adds each fill to every tracked recipe that uses its item. */
	public void onFills(List<Fill> fills)
	{
		boolean flipped = false;
		boolean changed = false;
		synchronized (this)
		{
			for (Fill f : fills)
			{
				boolean buy = "buy".equals(f.getSide());
				for (Recipe r : recipes)
				{
					if (buy && has(r.inputs, f.getItemId()))
					{
						r.spent += f.getPrice() * f.getQty();
						r.boughtIn += f.getQty();
						changed = true;
					}
					else if (!buy && has(r.outputs, f.getItemId()))
					{
						r.received += (f.getPrice() - SessionLog.tax(f.getItemId(), f.getPrice())) * f.getQty();
						r.soldOut += f.getQty();
						changed = true;
						flipped |= recordOutputFlip(r, f);
					}
				}
			}
			if (changed)
			{
				save();
			}
		}
		if (flipped && flipLog != null)
		{
			flipLog.flush();
		}
		if (changed)
		{
			fire();
		}
	}

	/** Adds fills found in the game's trade history, but only those after a recipe was started. */
	public void onHistory(List<Fill> fills)
	{
		boolean changed = false;
		synchronized (this)
		{
			for (Fill f : fills)
			{
				boolean buy = "buy".equals(f.getSide());
				for (Recipe r : recipes)
				{
					if (f.getTs() < r.since)
					{
						continue;
					}
					if (buy && has(r.inputs, f.getItemId()))
					{
						r.spent += f.getPrice() * f.getQty();
						r.boughtIn += f.getQty();
						changed = true;
					}
					else if (!buy && has(r.outputs, f.getItemId()))
					{
						r.received += (f.getPrice() - SessionLog.tax(f.getItemId(), f.getPrice())) * f.getQty();
						r.soldOut += f.getQty();
						changed = true;
					}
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
		autoDetect();
	}

	private static boolean has(List<Part> parts, int id)
	{
		for (Part p : parts)
		{
			if (p.id == id && id > 0)
			{
				return true;
			}
		}
		return false;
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
			store.write(FILE, gson.toJson(recipes));
		}
		catch (IOException e)
		{
			log.warn("Ryurex could not save recipes: {}", e.getClass().getSimpleName());
		}
	}
}
