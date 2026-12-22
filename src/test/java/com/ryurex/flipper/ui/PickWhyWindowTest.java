package com.ryurex.flipper.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.ryurex.flipper.api.PicksPage;
import org.junit.Test;

public class PickWhyWindowTest
{
	@Test
	public void timelineUsesTradeRateAndCapsAtFourHours()
	{
		PicksPage.Pick p = new PicksPage.Pick();
		p.setVol24h(6000);   // 1000 per 4 hours
		p.setQty(500);
		p.setTripsPerDay(2);
		double[] t = PickWhyWindow.timeline(p);
		assertEquals(2.0, t[0], 0.001);
		assertEquals(2.0, t[2], 0.001);
		assertEquals(8.0, t[1], 0.001);
		p.setQty(100_000);
		assertEquals(4.0, PickWhyWindow.timeline(p)[0], 0.001);
	}

	@Test
	public void unknownInputsStillGiveAPlan()
	{
		double[] t = PickWhyWindow.timeline(new PicksPage.Pick());
		assertTrue(t[0] > 0 && t[2] > 0 && t[1] >= 0);
	}
}
