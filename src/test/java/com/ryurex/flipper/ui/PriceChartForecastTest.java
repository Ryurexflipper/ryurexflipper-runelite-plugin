package com.ryurex.flipper.ui;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class PriceChartForecastTest
{
	private static List<List<Number>> points(long[][] rows)
	{
		List<List<Number>> out = new ArrayList<>();
		for (long[] r : rows)
		{
			out.add(Arrays.asList(r[0], r[1], r[2]));
		}
		return out;
	}

	@Test
	public void tooFewBarsGiveNoEstimate()
	{
		assertNull(PriceChart.Forecast.of(points(new long[][]{{1, 100, 110}, {2, 101, 111}})));
	}

	@Test
	public void estimateUsesRecentBarsQuartiles()
	{
		long[][] rows = new long[8][];
		for (int i = 0; i < 8; i++)
		{
			rows[i] = new long[]{i, 100 + i, 200 + i};
		}
		PriceChart.Forecast f = PriceChart.Forecast.of(points(rows));
		assertNotNull(f);
		// last 6 bars: lows 102..107, highs 202..207
		assertEquals(103, f.lowQ1);
		assertEquals(104, f.lowMid);
		assertEquals(105, f.lowQ3);
		assertEquals(204, f.highMid);
		assertEquals(104, f.suggestedBuy());
	}

	@Test
	public void barsWithoutTradesAreSkipped()
	{
		PriceChart.Forecast f = PriceChart.Forecast.of(points(new long[][]{
			{1, 100, 0}, {2, 0, 110}, {3, 100, 110}, {4, 102, 112}, {5, 104, 114}, {6, 0, 0}}));
		assertNotNull(f);
		assertEquals(100, f.lowMid);
		assertEquals(110, f.highMid);
	}

	@Test
	public void quartilesNearestRank()
	{
		assertArrayEquals(new long[]{2, 3, 4}, PriceChart.Forecast.quartiles(Arrays.asList(5L, 1L, 3L, 2L, 4L)));
	}
}
