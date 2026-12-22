package com.ryurex.flipper.api;

import com.google.gson.annotations.SerializedName;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import lombok.Data;

/** One item with its price history, from /api/v1/plugin/item. */
@Data
public class ItemPage
{
	private MarketRow item;
	private String range = "24h";
	private Chart chart = new Chart();
	/** Traded volume per window ("24h", "7d", "30d"), split into buy (at the low price) and sell (at the high price). */
	private Map<String, Volume> volumes = new LinkedHashMap<>();
	/** Last trades and price change; absent on older engines. */
	private Stats stats = new Stats();

	@Data
	public static class Stats
	{
		/** Last instant buy (low) and sell (high) price with their unix time; 0 when unknown. */
		private long low;
		@SerializedName("low_ts")
		private long lowTs;
		private long high;
		@SerializedName("high_ts")
		private long highTs;
		/** Mid price change in percent over 24 hours and 7 days; null when unknown. */
		@SerializedName("change_24h")
		private Double change24h;
		@SerializedName("change_7d")
		private Double change7d;
	}

	@Data
	public static class Chart
	{
		/** Each point is [unix seconds, buy (low) price, sell (high) price]; 0 means no trade in that bar. */
		private List<List<Number>> points = new ArrayList<>();
		private Stat low = new Stat();
		private Stat high = new Stat();
		private long volume;
		/** Traded volume per bar as [unix seconds, buy volume, sell volume]; absent on older engines. */
		private List<List<Number>> vol = new ArrayList<>();
	}

	@Data
	public static class Volume
	{
		private long buy;
		private long sell;
	}

	@Data
	public static class Stat
	{
		private long min;
		private long max;
		private long avg;
	}
}
