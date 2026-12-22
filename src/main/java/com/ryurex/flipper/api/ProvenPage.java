package com.ryurex.flipper.api;

import com.google.gson.annotations.SerializedName;
import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/**
 * Result of GET /api/v1/plugin/proven?source=actual|simulated|both. Real flips (made by users, verified by the server,
 * anonymous) and simulated flips (Ryurex's paper fleets) are separate rows, tagged by {@code source}.
 */
@Data
public class ProvenPage
{
	private String status = "";
	private String rule = "";
	private double evidenceDays;
	private int itemsTracked;
	private int itemsProven;
	private String source = "both";
	private int actualCount;
	private int simulatedCount;
	private List<Item> items = new ArrayList<>();

	@Data
	public static class Item
	{
		private int itemId;
		private String name = "";
		private int trips;
		private double winRate;
		private double fillRatio;
		@SerializedName("meanPerTripGp")
		private long meanPerTrip;
		@SerializedName("lowerBoundPerTrip")
		private long lowerBoundPerTrip;
		@SerializedName("profitPerSlotHourGp")
		private long profitPerSlotHour;
		private double spanDays;
		private long medianHoldSec;
		/** "actual" (real verified flips) or "simulated" (paper fleets, still being tested). */
		private String source = "";
		private int flips;
		private int users;
		private int days;
		private long avgBuyGp;
		private long avgSellGp;
		private long avgQty;
		private long avgProfitGp;
		private long netGp;
		private long lastTs;
		private long buyNow;
		private long sellNow;
		private long marginNow;
		private Double tStat;
	}
}
