package com.ryurex.flipper.ui;

import static org.junit.Assert.assertEquals;

import com.ryurex.flipper.api.FlipRow;
import com.ryurex.flipper.tracking.FlipLog;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class ItemFlipsTest
{
	private static FlipRow row(int id, long qty, long buy, long sell, long profit, long ts, String status)
	{
		FlipRow r = new FlipRow();
		r.setItemId(id);
		r.setName("Item " + id);
		r.setQty(qty);
		r.setBuy(buy);
		r.setSell(sell);
		r.setEstProfit(profit);
		r.setTs(ts);
		r.setStatus(status);
		return r;
	}

	@Test
	public void partialSalesBecomeOneRow()
	{
		List<ItemFlips> out = ItemFlips.of(Arrays.asList(
			row(139, 40, 5595, 5700, -360, 300, "closed"),
			row(139, 352, 5595, 5700, -3168, 200, "closed"),
			row(22978, 1, 41_250_000, 42_500_000, 400_000, 150, "closed"),
			row(139, 10, 5595, 5700, -90, 100, "closed")));
		assertEquals(2, out.size());
		ItemFlips p = out.get(0);
		assertEquals(402, p.soldQty);
		assertEquals(-3618, p.profit);
		assertEquals(3, p.sales);
		assertEquals(300, p.ts);
		assertEquals(5595, p.buyEach());
		assertEquals(5700, p.sellEach());
		assertEquals("402 sold", p.progress(0, 0));
	}

	@Test
	public void unsoldRestIsTheTotal()
	{
		ItemFlips p = ItemFlips.of(Arrays.asList(
			row(139, 402, 5595, 5700, -3618, 300, "closed"),
			row(139, 1598, 5595, 0, 0, 100, "open"))).get(0);
		assertEquals("402 / 2,000 sold", p.progress(0, 0));
		assertEquals("402 / 2,000 selling", p.progress(1598, 0));
		assertEquals(5595, p.buyEach());
	}

	@Test
	public void openItems()
	{
		ItemFlips p = ItemFlips.of(Arrays.asList(
			row(22869, 150, 100, 0, 0, 300, "open"),
			row(22869, 50, 200, 0, 0, 100, "open"))).get(0);
		assertEquals(true, p.isOpen());
		assertEquals(125, p.buyEach());
		assertEquals("200 bought", p.progress(0, 0));
		assertEquals("200 / 500 buying", p.progress(0, 300));
		assertEquals("0 / 200 selling", p.progress(200, 0));
	}

	@Test
	public void averagesAreWeighted()
	{
		ItemFlips p = ItemFlips.of(Arrays.asList(
			row(1, 1, 100, 300, 194, 2, "closed"),
			row(1, 3, 200, 100, -306, 1, "closed"))).get(0);
		assertEquals(175, p.buyEach());
		assertEquals(150, p.sellEach());
		assertEquals(-16.0, p.roiPct(), 0.001);
	}

	@Test
	public void localRecipeFlipsStayApart()
	{
		List<FlipLog.Flip> flips = new ArrayList<>();
		for (int i = 0; i < 3; i++)
		{
			FlipLog.Flip f = new FlipLog.Flip();
			f.itemId = 7;
			f.qty = 10;
			f.buy = 5;
			f.sell = 8;
			f.profit = 30;
			f.recipe = i == 2;
			flips.add(f);
		}
		List<List<FlipLog.Flip>> groups = ItemFlips.group(flips);
		assertEquals(2, groups.size());
		assertEquals(20, ItemFlips.sum(groups.get(0)).soldQty);
		assertEquals(60, ItemFlips.sum(groups.get(0)).profit);
	}
}
