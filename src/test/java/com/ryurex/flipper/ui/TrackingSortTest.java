package com.ryurex.flipper.ui;

import static org.junit.Assert.assertEquals;

import com.ryurex.flipper.api.FlipRow;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public class TrackingSortTest
{
	private static FlipRow row(String name, long ts, long profit)
	{
		FlipRow r = new FlipRow();
		r.setName(name);
		r.setTs(ts);
		r.setEstProfit(profit);
		return r;
	}

	private static List<String> order(int sort)
	{
		List<FlipRow> rows = new ArrayList<>();
		rows.add(row("Cake", 200, 50));
		rows.add(row("apple", 300, -10));
		rows.add(row("Bread", 100, 900));
		rows.sort(TrackingTab.rowOrder(sort));
		List<String> names = new ArrayList<>();
		for (FlipRow r : rows)
		{
			names.add(r.getName());
		}
		return names;
	}

	@Test
	public void newestAndOldest()
	{
		assertEquals(java.util.Arrays.asList("apple", "Cake", "Bread"), order(0));
		assertEquals(java.util.Arrays.asList("Bread", "Cake", "apple"), order(1));
	}

	@Test
	public void profitHighAndLow()
	{
		assertEquals(java.util.Arrays.asList("Bread", "Cake", "apple"), order(2));
		assertEquals(java.util.Arrays.asList("apple", "Cake", "Bread"), order(3));
	}

	@Test
	public void alphabeticalIgnoresCase()
	{
		assertEquals(java.util.Arrays.asList("apple", "Bread", "Cake"), order(4));
	}
}
