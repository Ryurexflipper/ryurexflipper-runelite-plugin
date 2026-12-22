package com.ryurex.flipper.tracking;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.google.gson.Gson;
import org.junit.Test;

public class GeHistoryImportTest
{
	private static String history(long now)
	{
		long t1 = now - 3_600_000L;
		long t2 = now - 1_800_000L;
		return "[{\"b\":true,\"i\":1639,\"q\":10000,\"p\":571,\"t\":" + t1 + "},"
			+ "{\"b\":false,\"i\":1639,\"q\":8120,\"p\":609,\"t\":" + t2 + "}]";
	}

	@Test
	public void importsOnceAndPricesHeldStock()
	{
		Gson gson = new Gson();
		TradeLog trades = new TradeLog(gson);
		FlipLog flips = new FlipLog(gson);
		RecipeBook recipes = new RecipeBook(gson);
		trades.start(null);
		flips.start(null);
		recipes.start(null);
		GeHistoryImport imp = new GeHistoryImport(gson, trades, flips, recipes);
		String json = history(System.currentTimeMillis());

		GeHistoryImport.Result first = imp.importHistory(json, "acc");
		assertEquals(2, first.added);
		assertEquals(1, flips.recent(10, "acc").size());
		// sold 8120 at 609 less tax, bought at 571: 26 each
		long expected = (609 - SessionLog.tax(1639, 609) - 571) * 8120;
		assertEquals(expected, flips.recent(10, "acc").get(0).profit);
		// 1880 still held at 571
		assertEquals(571, trades.heldCost("acc", 1639));

		GeHistoryImport.Result second = imp.importHistory(json, "acc");
		assertEquals(0, second.added);
		assertEquals(1, flips.recent(10, "acc").size());
		assertTrue(trades.forItem(1639, "acc", 10).size() == 2);
	}

	@Test
	public void historyRecordDoesNotRecountLivePartialFills()
	{
		Gson gson = new Gson();
		TradeLog trades = new TradeLog(gson);
		FlipLog flips = new FlipLog(gson);
		RecipeBook recipes = new RecipeBook(gson);
		trades.start(null);
		flips.start(null);
		recipes.start(null);
		GeHistoryImport imp = new GeHistoryImport(gson, trades, flips, recipes);
		long now = System.currentTimeMillis();
		long t3 = now - 600_000L;
		// the live client saw 819 and 72 of the last 1,880 sell offer
		trades.onFills(java.util.Arrays.asList(
			new Fill("live-a", "acc", 0, 1639, "sell", 819, 607, t3 / 1000 - 300, false),
			new Fill("live-b", "acc", 0, 1639, "sell", 72, 607, t3 / 1000 - 120, false)));
		String json = "[{\"b\":true,\"i\":1639,\"q\":10000,\"p\":571,\"t\":" + (now - 3_600_000L) + "},"
			+ "{\"b\":false,\"i\":1639,\"q\":8120,\"p\":609,\"t\":" + (now - 1_800_000L) + "},"
			+ "{\"b\":false,\"i\":1639,\"q\":1880,\"p\":607,\"t\":" + t3 + "}]";

		imp.importHistory(json, "acc");
		long sold = 0;
		for (TradeLog.Trade t : trades.forItem(1639, "acc", 50))
		{
			if (!t.buy)
			{
				sold += t.qty;
			}
		}
		assertEquals(10_000, sold);

		// running again adds nothing
		assertEquals(0, imp.importHistory(json, "acc").added);
	}
}
