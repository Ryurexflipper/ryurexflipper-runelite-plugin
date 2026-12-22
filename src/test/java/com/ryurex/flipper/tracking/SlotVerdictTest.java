package com.ryurex.flipper.tracking;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class SlotVerdictTest
{
	@Test
	public void buyAtOrAboveMarketIsCompetitive()
	{
		assertEquals(SlotVerdict.Kind.COMPETITIVE, SlotVerdict.of(true, 1000, 1000, 1100).getKind());
		assertEquals(SlotVerdict.Kind.COMPETITIVE, SlotVerdict.of(true, 1020, 1000, 1100).getKind());
	}

	@Test
	public void buyBelowMarketIsUndercut()
	{
		SlotVerdict v = SlotVerdict.of(true, 980, 1000, 1100);
		assertEquals(SlotVerdict.Kind.UNDERCUT, v.getKind());
		assertEquals(-20, v.getDiff());
	}

	@Test
	public void sellAboveMarketIsUndercut()
	{
		assertEquals(SlotVerdict.Kind.UNDERCUT, SlotVerdict.of(false, 1120, 1000, 1100).getKind());
		assertEquals(SlotVerdict.Kind.COMPETITIVE, SlotVerdict.of(false, 1090, 1000, 1100).getKind());
	}

	@Test
	public void farFromMarketIsFlaggedEitherWay()
	{
		assertEquals(SlotVerdict.Kind.CHECK, SlotVerdict.of(true, 100, 1000, 1100).getKind());
		assertEquals(SlotVerdict.Kind.CHECK, SlotVerdict.of(false, 1300, 1000, 1100).getKind());
		assertEquals(SlotVerdict.Kind.CHECK, SlotVerdict.of(false, 500, 1000, 1100).getKind());
	}

	@Test
	public void tinyDifferenceIsNoise()
	{
		assertEquals(SlotVerdict.Kind.COMPETITIVE, SlotVerdict.of(true, 9990, 10000, 11000).getKind());
	}

	@Test
	public void missingMarketIsNotFlagged()
	{
		assertEquals(SlotVerdict.Kind.COMPETITIVE, SlotVerdict.of(true, 500, 0, 0).getKind());
	}

	@Test
	public void progressIsClamped()
	{
		assertEquals(0.5, SlotVerdict.progress(5, 10), 1e-9);
		assertEquals(0, SlotVerdict.progress(5, 0), 1e-9);
		assertEquals(1, SlotVerdict.progress(20, 10), 1e-9);
	}
}
