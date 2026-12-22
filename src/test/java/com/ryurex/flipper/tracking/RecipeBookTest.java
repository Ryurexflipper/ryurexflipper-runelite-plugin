package com.ryurex.flipper.tracking;

import com.google.gson.Gson;
import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;
import static org.junit.Assert.*;

public class RecipeBookTest
{
	private static RecipeBook.Part part(int id, int qty)
	{
		RecipeBook.Part p = new RecipeBook.Part();
		p.id = id;
		p.qty = qty;
		return p;
	}

	private static Fill fill(int item, String side, int qty, long price)
	{
		return new Fill("u" + item + side + qty, "a", 0, item, side, qty, price, 1, false);
	}

	@Test
	public void addsInputsSpentAndOutputsReceivedAfterTax()
	{
		RecipeBook book = new RecipeBook(new Gson());
		book.start(null);
		book.track("potions:x", "Brew (3>4)", Collections.singletonList(part(1, 4)), Collections.singletonList(part(2, 3)));
		book.onFills(Arrays.asList(fill(1, "buy", 400, 4000), fill(2, "sell", 300, 6000), fill(99, "buy", 5, 10)));
		RecipeBook.Recipe r = book.snapshot().get(0);
		assertEquals(1_600_000, r.spent);
		assertEquals(300 * (6000 - 120), r.received);
		assertEquals(100, r.runsSold());
	}

	@Test
	public void unknownItemIdsAreIgnoredAndDuplicateTrackIsNoOp()
	{
		RecipeBook book = new RecipeBook(new Gson());
		book.start(null);
		book.track("k", "L", Collections.singletonList(part(0, 1)), Collections.singletonList(part(2, 1)));
		book.track("k", "L", Collections.emptyList(), Collections.emptyList());
		book.onFills(Arrays.asList(fill(0, "buy", 10, 10)));
		assertEquals(1, book.snapshot().size());
		assertEquals(0, book.snapshot().get(0).spent);
	}

	@Test
	public void sellingAnOutputAfterBuyingTheInputsRegistersTheRecipe()
	{
		Gson gson = new Gson();
		RecipeBook book = new RecipeBook(gson);
		TradeLog trades = new TradeLog(gson);
		book.start(null);
		trades.start(null);
		book.setTradeLog(trades);
		RecipeBook.Recipe c = new RecipeBook.Recipe();
		c.key = "saplings:x";
		c.label = "Sapling";
		c.inputs = Collections.singletonList(part(1, 1));
		c.outputs = Collections.singletonList(part(2, 1));
		book.setCatalog(Collections.singletonList(c));
		assertEquals(0, book.snapshot().size());
		trades.onFills(Arrays.asList(fill(1, "buy", 100, 1000)));
		book.autoDetect();
		assertEquals("a buy alone is not a recipe", 0, book.snapshot().size());
		trades.onFills(Arrays.asList(fill(2, "sell", 50, 3000)));
		book.autoDetect();
		assertEquals(1, book.snapshot().size());
		RecipeBook.Recipe r = book.snapshot().get(0);
		assertTrue(r.auto);
		assertEquals(100_000, r.spent);
		assertEquals(50, r.soldOut);
	}
}
