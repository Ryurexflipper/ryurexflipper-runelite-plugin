package com.ryurex.flipper.tracking;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class TimeRangeTest
{
	private static final long NOW = 1_800_000_000L;

	@Test
	public void allTimeAndUnknownIndexShowEverything()
	{
		assertEquals(0, TimeRange.since(3, NOW));
		assertEquals(0, TimeRange.since(99, NOW));
		assertEquals(0, TimeRange.since(-1, NOW));
		assertTrue(TimeRange.contains(3, 1, NOW));
	}

	@Test
	public void windowsAreInclusiveAtTheEdge()
	{
		assertEquals(NOW - 86_400, TimeRange.since(0, NOW));
		assertTrue(TimeRange.contains(0, NOW - 86_400, NOW));
		assertFalse(TimeRange.contains(0, NOW - 86_401, NOW));
		assertTrue(TimeRange.contains(1, NOW - 6 * 86_400, NOW));
		assertFalse(TimeRange.contains(1, NOW - 8 * 86_400, NOW));
		assertTrue(TimeRange.contains(2, NOW - 29 * 86_400, NOW));
		assertFalse(TimeRange.contains(2, NOW - 31 * 86_400, NOW));
	}

	@Test
	public void labelsMatchTheIndexes()
	{
		assertEquals("Today", TimeRange.LABELS[0]);
		assertEquals("All time", TimeRange.LABELS[3]);
		assertEquals(4, TimeRange.LABELS.length);
	}
}
