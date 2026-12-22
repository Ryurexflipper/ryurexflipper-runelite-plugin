package com.ryurex.flipper.tracking;

import com.google.gson.Gson;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.Test;
import static org.junit.Assert.*;

public class BuyLimitsTest
{
	private static Fill buy(String acct, int item, int qty, long ts, boolean burst)
	{
		return new Fill("u" + ts + qty, acct, 0, item, "buy", qty, 100, ts, burst);
	}

	@Test
	public void firstBuyOpensFourHourWindowAndAddsUp()
	{
		AtomicLong now = new AtomicLong(1000);
		BuyLimits b = new BuyLimits(new Gson(), now::get);
		b.start(null);
		b.onFills(Arrays.asList(buy("a", 1, 100, 1000, false)));
		now.set(2000);
		b.onFills(Arrays.asList(buy("a", 1, 50, 2000, false)));
		assertEquals(150, b.bought("a", 1));
		assertEquals(1000 + BuyLimits.WINDOW_S - 2000, b.secondsLeft("a", 1));
		assertEquals(350, b.remaining("a", 1, 500));
	}

	@Test
	public void windowResetsAfterFourHoursAndAccountsAreSeparate()
	{
		AtomicLong now = new AtomicLong(0);
		BuyLimits b = new BuyLimits(new Gson(), now::get);
		b.start(null);
		b.onFills(Arrays.asList(buy("a", 1, 100, 0, false), buy("b", 1, 7, 0, false)));
		now.set(BuyLimits.WINDOW_S + 1);
		assertEquals(0, b.bought("a", 1));
		b.onFills(Arrays.asList(buy("a", 1, 30, BuyLimits.WINDOW_S + 1, false)));
		assertEquals(30, b.bought("a", 1));
		assertEquals(0, b.bought("b", 1));
	}

	@Test
	public void loginReplaysAndSellsAreIgnored()
	{
		AtomicLong now = new AtomicLong(10);
		BuyLimits b = new BuyLimits(new Gson(), now::get);
		b.start(null);
		b.onFills(Arrays.asList(buy("a", 1, 100, 10, true),
			new Fill("s", "a", 0, 1, "sell", 100, 100, 10, false)));
		assertEquals(0, b.bought("a", 1));
		assertEquals("", b.describe("a", 1, 500));
	}

	@Test
	public void doseVariantsShareOneLimit()
	{
		AtomicLong now = new AtomicLong(0);
		BuyLimits b = new BuyLimits(new Gson(), now::get);
		b.start(null);
		b.learn(2434, "Prayer potion(4)");
		b.learn(139, "Prayer potion(3)");
		b.learn(9999, "Abyssal whip");
		b.onFills(Arrays.asList(buy("a", 2434, 100, 0, false)));
		assertEquals(100, b.bought("a", 139));
		assertEquals(0, b.bought("a", 9999));
	}
}
