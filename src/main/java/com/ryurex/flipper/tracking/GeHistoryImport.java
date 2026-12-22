package com.ryurex.flipper.tracking;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import com.google.gson.annotations.SerializedName;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.inject.Inject;
import javax.inject.Singleton;
import lombok.extern.slf4j.Slf4j;

/**
 * Reads RuneLite's own Grand Exchange trade history (the one in the game's History window, kept by the built-in
 * Grand Exchange plugin) and adds what this plugin never saw live: trades from before it was running, or from a
 * time its tracking was stalled. Nothing is counted twice: a history record is skipped when live fills of the same
 * item and side already cover its quantity, and every imported record is remembered by its own key.
 *
 * Local only. Nothing from here is sent to the server.
 */
@Slf4j
@Singleton
public class GeHistoryImport
{
	/** One record of the built-in plugin's history: buy flag, item, quantity, price each, time in milliseconds. */
	static class Rec
	{
		@SerializedName("b")
		boolean buy;
		@SerializedName("i")
		int itemId;
		@SerializedName("q")
		int qty;
		@SerializedName("p")
		long price;
		@SerializedName("t")
		long ms;
	}

	/** How far before a history record live fills may lie and still count as the same offer. */
	private static final long OFFER_WINDOW_S = 3 * 24 * 3600L;

	private final Gson gson;
	private final TradeLog trades;
	private final FlipLog flips;
	private final RecipeBook recipes;

	@Inject
	public GeHistoryImport(Gson gson, TradeLog trades, FlipLog flips, RecipeBook recipes)
	{
		this.gson = gson;
		this.trades = trades;
		this.flips = flips;
		this.recipes = recipes;
	}

	/** Result of one import, for the status line in Settings. */
	public static final class Result
	{
		public final int read;
		public final int added;
		public final int already;
		/** The fills that were new, so the caller can send them to the server. */
		public final List<Fill> fills;

		Result(int read, int added, int already, List<Fill> fills)
		{
			this.fills = fills;
			this.read = read;
			this.added = added;
			this.already = already;
		}

		@Override
		public String toString()
		{
			return added + " new, " + already + " already known, " + read + " in the game's history";
		}
	}

	/** Parses the stored history text; empty when it is missing or not readable. */
	List<Rec> parse(String json)
	{
		if (json == null || json.trim().isEmpty())
		{
			return new ArrayList<>();
		}
		try
		{
			Rec[] all = gson.fromJson(json, Rec[].class);
			List<Rec> out = new ArrayList<>();
			if (all != null)
			{
				for (Rec r : all)
				{
					if (r != null && r.itemId > 0 && r.qty > 0 && r.price > 0 && r.ms > 0)
					{
						out.add(r);
					}
				}
			}
			out.sort(Comparator.comparingLong(r -> r.ms));
			return out;
		}
		catch (JsonSyntaxException e)
		{
			log.warn("Ryurex could not read the game's trade history");
			return new ArrayList<>();
		}
	}

	/**
	 * Imports the records this plugin does not know yet. {@code account} is the plugin's account id for the
	 * current character. Safe to run again: records already imported or already seen live are skipped.
	 */
	public Result importHistory(String json, String account)
	{
		List<Rec> recs = parse(json);
		// only the last 30 days are added as trades and flips; older records still price what you hold
		long cutoff = System.currentTimeMillis() / 1000 - 30 * 24 * 3600L;
		int added = 0;
		int already = 0;
		List<Fill> newFills = new ArrayList<>();
		// position per item over the whole history, to price each sell with what it cost
		Map<Integer, long[]> pos = new HashMap<>();
		// live quantity per item and side already matched to an earlier history record in this run
		Map<Long, Long> claimed = new HashMap<>();
		for (Rec r : recs)
		{
			long ts = r.ms / 1000;
			long[] p = pos.computeIfAbsent(r.itemId, k -> new long[2]);
			// a history record is the full offer; live partial fills of that offer are part of it
			long side = r.itemId * 2L + (r.buy ? 1 : 0);
			long live = trades.liveQty(account, r.itemId, r.buy, ts - OFFER_WINDOW_S, ts + 60)
				- claimed.getOrDefault(side, 0L);
			long covered = Math.max(0, Math.min(r.qty, live));
			claimed.merge(side, covered, Long::sum);
			int rest = (int) (r.qty - covered);
			boolean seen = rest <= 0 || trades.hasImported(account, r.itemId, r.buy, r.qty, r.price, r.ms);
			if (r.buy)
			{
				p[0] += r.qty;
				p[1] += r.price * r.qty;
			}
			long cost = 0;
			if (!r.buy && p[0] > 0)
			{
				cost = p[1] / p[0];
				long used = Math.min(r.qty, p[0]);
				p[1] -= cost * used;
				p[0] -= used;
			}
			if (seen || ts < cutoff)
			{
				if (seen)
				{
					already++;
				}
				continue;
			}
			// only the part of the offer that live fills did not already record
			trades.addImported(account, r.itemId, r.buy, rest, r.price, r.ms);
			added++;
			newFills.add(new Fill("gehist-" + r.ms + "-" + r.itemId + "-" + rest, account, -1, r.itemId,
				r.buy ? "buy" : "sell", rest, r.price, ts, false));
			if (!r.buy && cost > 0)
			{
				long tax = SessionLog.tax(r.itemId, r.price);
				flips.recordIfNew(account, r.itemId, rest, cost, r.price, (r.price - tax - cost) * rest, ts);
			}
		}
		if (!newFills.isEmpty())
		{
			recipes.onHistory(newFills);
		}
		// what you still hold of each item and at what average price, for the slot card
		Map<Integer, Long> held = new HashMap<>();
		for (Map.Entry<Integer, long[]> e : pos.entrySet())
		{
			if (e.getValue()[0] > 0)
			{
				held.put(e.getKey(), e.getValue()[1] / e.getValue()[0]);
			}
		}
		trades.setHeldCost(account, held);
		return new Result(recs.size(), added, already, newFills);
	}
}
