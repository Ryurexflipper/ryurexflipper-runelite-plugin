package com.ryurex.flipper.tracking;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import net.runelite.api.GrandExchangeOfferState;
import org.junit.Before;
import org.junit.Test;
import static net.runelite.api.GrandExchangeOfferState.*;
import static org.junit.Assert.*;

public class OfferTrackerTest
{
	private static final int WHIP = 4151;
	private final AtomicInteger ids = new AtomicInteger();
	private OfferTracker t;

	@Before
	public void setUp()
	{
		t = new OfferTracker("acct", () -> "uuid-" + ids.incrementAndGet() + "-xxxxxxxx");
	}

	private static OfferSnapshot snap(GrandExchangeOfferState s, int sold, int total, long price, long spent)
	{
		return new OfferSnapshot(s, WHIP, sold, total, price, spent);
	}

	private List<Fill> feed(int slot, OfferSnapshot o)
	{
		return t.onOffer(slot, o, true, false, 1_700_000_000L);
	}

	@Test
	public void newOfferWithNoFillsReportsNothing()
	{
		assertTrue(feed(0, snap(BUYING, 0, 10, 100, 0)).isEmpty());
	}

	@Test
	public void partialFillsReportOnlyTheDifference()
	{
		feed(0, snap(BUYING, 0, 10, 1000, 0));
		List<Fill> a = feed(0, snap(BUYING, 4, 10, 1000, 3900));
		assertEquals(1, a.size());
		assertEquals(4, a.get(0).getQty());
		assertEquals(975, a.get(0).getPrice());
		assertEquals("buy", a.get(0).getSide());
		List<Fill> b = feed(0, snap(BOUGHT, 10, 10, 1000, 9800));
		assertEquals(6, b.get(0).getQty());
		assertEquals(983, b.get(0).getPrice()); // (9800-3900)/6 = 983.3
	}

	@Test
	public void sameUpdateTwiceIsNotCountedTwice()
	{
		feed(0, snap(BUYING, 0, 10, 1000, 0));
		assertEquals(1, feed(0, snap(BUYING, 4, 10, 1000, 4000)).size());
		assertTrue(feed(0, snap(BUYING, 4, 10, 1000, 4000)).isEmpty());
	}

	@Test
	public void offerThatFillsInstantlyReportsOnFirstEvent()
	{
		List<Fill> f = feed(3, snap(SOLD, 10, 10, 500, 5000));
		assertEquals(1, f.size());
		assertEquals("sell", f.get(0).getSide());
		assertEquals(3, f.get(0).getSlot());
	}

	@Test
	public void loginBurstAdoptsBaselineWithoutReporting()
	{
		assertTrue(t.onOffer(0, snap(BUYING, 4, 10, 1000, 4000), true, true, 1L).isEmpty());
		// afterwards only new progress counts
		List<Fill> f = feed(0, snap(BUYING, 7, 10, 1000, 7000));
		assertEquals(3, f.get(0).getQty());
		assertFalse(f.get(0).isLoginBurst());
	}

	@Test
	public void loginBurstWithRememberedSlotStillReportsOfflineProgress()
	{
		feed(0, snap(BUYING, 2, 10, 1000, 2000));
		List<Fill> f = t.onOffer(0, snap(BUYING, 6, 10, 1000, 6000), true, true, 1L);
		assertEquals(4, f.get(0).getQty());
		assertTrue(f.get(0).isLoginBurst());
	}

	@Test
	public void emptyWhileNotLoggedInIsIgnored()
	{
		feed(0, snap(BUYING, 4, 10, 1000, 4000));
		t.onOffer(0, new OfferSnapshot(EMPTY, 0, 0, 0, 0, 0), false, false, 1L);
		// still remembered: no phantom 4-item fill
		assertTrue(feed(0, snap(BUYING, 4, 10, 1000, 4000)).isEmpty());
	}

	@Test
	public void emptyWhileLoggedInClearsSlotSoTheNextOfferStartsFresh()
	{
		feed(0, snap(SOLD, 10, 10, 500, 5000));
		feed(0, new OfferSnapshot(EMPTY, 0, 0, 0, 0, 0));
		List<Fill> f = feed(0, snap(BUYING, 2, 5, 400, 800));
		assertEquals(2, f.get(0).getQty());
		assertEquals("buy", f.get(0).getSide());
	}

	@Test
	public void cancelAfterPartialFillReportsOnlyTheFilledPart()
	{
		feed(0, snap(BUYING, 0, 1000, 2000, 0));
		feed(0, snap(BUYING, 300, 1000, 2000, 600_000));
		assertTrue(feed(0, snap(CANCELLED_BUY, 300, 1000, 2000, 600_000)).isEmpty());
	}

	@Test
	public void totalsGoingBackwardsRebaselineAndReportNothing()
	{
		feed(0, snap(BUYING, 8, 10, 1000, 8000));
		assertTrue(feed(0, snap(BUYING, 2, 10, 1000, 2000)).isEmpty());
		assertEquals(1, feed(0, snap(BUYING, 5, 10, 1000, 5000)).get(0).getQty() - 2);
	}

	@Test
	public void uuidsAreUnique()
	{
		feed(0, snap(BUYING, 0, 10, 1000, 0));
		Set<String> seen = new HashSet<>();
		for (int i = 1; i <= 5; i++)
		{
			seen.add(feed(0, snap(BUYING, i, 10, 1000, i * 1000L)).get(0).getUuid());
		}
		assertEquals(5, seen.size());
	}

	@Test
	public void stateSurvivesExportAndRestore()
	{
		feed(0, snap(BUYING, 4, 10, 1000, 4000));
		OfferTracker other = new OfferTracker("acct", () -> "uuid-other-xxxxxxxx");
		other.restore(t.exportState());
		assertTrue(other.onOffer(0, snap(BUYING, 4, 10, 1000, 4000), true, false, 1L).isEmpty());
		assertEquals(2, other.onOffer(0, snap(BUYING, 6, 10, 1000, 6000), true, false, 1L).get(0).getQty());
	}

	@Test
	public void badSlotOrItemIsIgnored()
	{
		assertTrue(t.onOffer(9, snap(BUYING, 1, 10, 1, 1), true, false, 1L).isEmpty());
		assertTrue(t.onOffer(0, new OfferSnapshot(BUYING, 0, 1, 10, 1, 1), true, false, 1L).isEmpty());
	}
}
