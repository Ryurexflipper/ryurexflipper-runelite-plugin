package com.ryurex.flipper.ui;

import com.ryurex.flipper.api.FlipRow;
import com.ryurex.flipper.tracking.FlipLog;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** All flips of one item added up: the GE fills an offer in parts, and every part is stored as its own flip. */
final class ItemFlips
{
	int itemId;
	String name;
	long soldQty;
	/** Bought, not sold yet. */
	long openQty;
	long profit;
	/** Newest part. */
	long ts;
	int sales;
	private long cost;
	private long received;
	private long openCost;

	static List<ItemFlips> of(List<FlipRow> rows)
	{
		Map<Integer, ItemFlips> byItem = new LinkedHashMap<>();
		for (FlipRow f : rows)
		{
			ItemFlips g = byItem.computeIfAbsent(f.getItemId(), k -> new ItemFlips());
			g.itemId = f.getItemId();
			if (g.name == null || g.name.isEmpty())
			{
				g.name = f.getName();
			}
			g.ts = Math.max(g.ts, f.getTs());
			if (f.isOpen())
			{
				g.openQty += f.getQty();
				g.openCost += f.getBuy() * f.getQty();
			}
			else
			{
				g.addSale(f.getQty(), f.getBuy(), f.getSell(), f.getEstProfit());
			}
		}
		return new ArrayList<>(byItem.values());
	}

	/** Recipe flips stay apart: their buy price is the cost of the inputs. */
	static List<List<FlipLog.Flip>> group(List<FlipLog.Flip> flips)
	{
		Map<String, List<FlipLog.Flip>> byItem = new LinkedHashMap<>();
		for (FlipLog.Flip f : flips)
		{
			byItem.computeIfAbsent(f.itemId + (f.recipe ? "r" : ""), k -> new ArrayList<>()).add(f);
		}
		return new ArrayList<>(byItem.values());
	}

	/** Of one group from {@link #group}. */
	static ItemFlips sum(List<FlipLog.Flip> flips)
	{
		ItemFlips g = new ItemFlips();
		for (FlipLog.Flip f : flips)
		{
			g.itemId = f.itemId;
			g.ts = Math.max(g.ts, f.ts);
			g.addSale(f.qty, f.buy, f.sell, f.profit);
		}
		return g;
	}

	private void addSale(long qty, long buy, long sell, long gain)
	{
		soldQty += qty;
		cost += buy * qty;
		received += sell * qty;
		profit += gain;
		sales++;
	}

	boolean isOpen()
	{
		return sales == 0;
	}

	/** Average per item. */
	long buyEach()
	{
		return soldQty > 0 ? Math.round((double) cost / soldQty) : openQty > 0 ? Math.round((double) openCost / openQty) : 0;
	}

	long sellEach()
	{
		return soldQty > 0 ? Math.round((double) received / soldQty) : 0;
	}

	double roiPct()
	{
		return cost > 0 ? profit * 100.0 / cost : 0;
	}

	/** {@code selling} and {@code buying}: what live GE offers for this item still have to fill. */
	String progress(long selling, long buying)
	{
		if (isOpen() && selling <= 0)
		{
			return buying > 0 ? Fmt.exact(openQty) + " / " + Fmt.exact(openQty + buying) + " buying"
				: Fmt.exact(openQty) + " bought";
		}
		long total = soldQty + Math.max(openQty, selling);
		String done = total > soldQty ? Fmt.exact(soldQty) + " / " + Fmt.exact(total) : Fmt.exact(soldQty);
		return done + (selling > 0 ? " selling" : " sold");
	}
}
