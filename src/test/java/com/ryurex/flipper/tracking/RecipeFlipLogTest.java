package com.ryurex.flipper.tracking;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.google.gson.Gson;
import java.util.Arrays;
import org.junit.Test;

public class RecipeFlipLogTest
{
	private static final int SEED = 22877;
	private static final int SAPLING = 22866;

	private static TradeLog.Trade trade(int item, boolean buy, int qty, long price, long ts)
	{
		TradeLog.Trade t = new TradeLog.Trade();
		t.account = "acc";
		t.itemId = item;
		t.buy = buy;
		t.qty = qty;
		t.price = price;
		t.ts = ts;
		return t;
	}

	private static RecipeFlipLog.Use use(TradeLog.Trade t, int qty)
	{
		RecipeFlipLog.Use u = new RecipeFlipLog.Use();
		u.offer = RecipeFlipLog.key(t);
		u.itemId = t.itemId;
		u.qty = qty;
		u.price = t.price;
		u.ts = t.ts;
		return u;
	}

	@Test
	public void dragonfruitSeedsBecomeOneRecipeFlip()
	{
		Gson gson = new Gson();
		RecipeBook book = new RecipeBook(gson);
		FlipLog flips = new FlipLog(gson);
		book.setFlipLog(flips);
		book.start(null);
		flips.start(null);

		TradeLog.Trade a = trade(SEED, true, 125, 151_810, 1000);
		TradeLog.Trade b = trade(SEED, true, 75, 151_910, 2000);
		TradeLog.Trade sell = trade(SAPLING, false, 200, 157_400, 90_000);

		RecipeBook.Recipe r = new RecipeBook.Recipe();
		r.key = "dragonfruit-sapling";
		r.label = "Making Dragonfruit sapling";
		RecipeBook.Part in = new RecipeBook.Part();
		in.id = SEED;
		RecipeBook.Part out = new RecipeBook.Part();
		out.id = SAPLING;
		r.inputs = Arrays.asList(in);
		r.outputs = Arrays.asList(out);

		RecipeFlipLog.Flip f = new RecipeFlipLog.Flip();
		f.account = "acc";
		f.recipeKey = r.key;
		f.ts = sell.ts;
		f.inputs.add(use(a, 125));
		f.inputs.add(use(b, 75));
		f.outputs.add(use(sell, 200));
		book.combine(r, f);

		long cost = 125L * 151_810 + 75L * 151_910;
		long revenue = (157_400 - SessionLog.tax(SAPLING, 157_400)) * 200L;
		assertEquals(revenue - cost, f.profit());
		assertEquals(200, book.recipeFlips().used(RecipeFlipLog.key(a)) + book.recipeFlips().used(RecipeFlipLog.key(b)));
		assertTrue(book.recipeFlips().consumedItem(SEED, Arrays.asList(a, b)));
		assertTrue(book.tracking(r.key));
		assertEquals(1, flips.recent(10, "acc").size());
		assertEquals(revenue - cost, flips.recent(10, "acc").get(0).profit);

		book.deleteRecipeFlip(f.id);
		assertFalse(book.recipeFlips().consumedItem(SEED, Arrays.asList(a, b)));
		assertEquals(0, flips.recent(10, "acc").size());
	}
}
