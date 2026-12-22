package com.ryurex.flipper.tracking;

import com.google.gson.Gson;
import java.io.IOException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.*;

public class SessionLogTest
{
	private static class MemoryStore implements StateStore
	{
		final Map<String, String> files = new HashMap<>();

		@Override
		public String read(String name) throws IOException
		{
			return files.get(name);
		}

		@Override
		public void write(String name, String content) throws IOException
		{
			files.put(name, content);
		}
	}

	private static Fill fill(String side, int qty, long price, long ts)
	{
		return new Fill("u" + ts + side, "a", 0, 4151, side, qty, price, ts, false);
	}

	@Test
	public void profitUsesAveragePaidPriceAndTax()
	{
		SessionLog log = new SessionLog(new Gson());
		log.start(null);
		log.onFills(Arrays.asList(fill("buy", 10, 1000, 100), fill("sell", 10, 1100, 200)));
		SessionLog.Session s = log.current(null);
		assertEquals((1100 - 22) * 10 - 10 * 1000, s.profit);
		assertEquals(10 * 1000, s.matchedCost);
		assertEquals(22 * 10, s.taxPaid);
		assertEquals(1, s.flips);
		assertEquals(2, s.trades);
	}

	private static Fill fillFor(String account, String side, int qty, long price, long ts)
	{
		return new Fill("u" + account + ts + side, account, 0, 4151, side, qty, price, ts, false);
	}

	@Test
	public void accountsAreKeptSeparate()
	{
		SessionLog log = new SessionLog(new Gson());
		log.start(null);
		log.onFills(Arrays.asList(fillFor("a", "buy", 10, 1000, 100), fillFor("a", "sell", 10, 1100, 200),
			fillFor("b", "buy", 5, 2000, 100), fillFor("b", "sell", 5, 1000, 200)));
		assertEquals(780, log.current("a").profit);
		assertEquals(5 * (1000 - 20) - 5 * 2000, log.current("b").profit);
		assertEquals(780 + 5 * (1000 - 20) - 5 * 2000, log.current(null).profit);
		// a sell on one account must not use the other account's buys
		log.onFills(Arrays.asList(fillFor("c", "sell", 3, 1000, 300)));
		assertEquals(0, log.current("c").profit);
		assertEquals(3, log.accountIds().size());
	}

	@Test
	public void newSessionOnlyClosesTheChosenAccount()
	{
		SessionLog log = new SessionLog(new Gson());
		log.start(null);
		log.onFills(Arrays.asList(fillFor("a", "buy", 1, 1000, 100), fillFor("b", "buy", 1, 1000, 100)));
		log.newSession("a");
		assertEquals(0, log.current("a").trades);
		assertEquals(1, log.current("b").trades);
	}

	@Test
	public void sellWithoutKnownCostAddsNoProfit()
	{
		SessionLog log = new SessionLog(new Gson());
		log.start(null);
		log.onFills(Arrays.asList(fill("sell", 5, 1000, 100)));
		assertEquals(0, log.current(null).profit);
		assertEquals(5 * (1000 - 20), log.current(null).received);
	}

	@Test
	public void longGapStartsNewSessionAndKeepsStock()
	{
		SessionLog log = new SessionLog(new Gson());
		log.start(null);
		log.onFills(Arrays.asList(fill("buy", 10, 1000, 100)));
		log.onFills(Arrays.asList(fill("sell", 10, 1100, 100 + SessionLog.IDLE_GAP_S + 1)));
		assertEquals(780, log.current(null).profit);
		assertEquals(2, log.allTime(null)[2]);
		assertEquals(780, log.allTime(null)[0]);
	}

	@Test
	public void survivesARestart()
	{
		MemoryStore store = new MemoryStore();
		SessionLog first = new SessionLog(new Gson());
		first.start(store);
		first.onFills(Arrays.asList(fill("buy", 10, 1000, 100)));
		SessionLog second = new SessionLog(new Gson());
		second.start(store);
		second.onFills(Arrays.asList(fill("sell", 10, 1100, 200)));
		assertEquals(780, second.current(null).profit);
	}
}
