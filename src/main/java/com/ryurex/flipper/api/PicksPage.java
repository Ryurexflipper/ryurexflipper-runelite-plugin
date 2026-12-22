package com.ryurex.flipper.api;

import com.google.gson.annotations.SerializedName;
import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/** Result of GET /api/v1/plugin/picks: suggested flips for the gold you have. */
@Data
public class PicksPage
{
	private long capital;
	private int total;
	private String note = "";
	private List<Pick> rows = new ArrayList<>();

	@Data
	public static class Pick
	{
		private int id;
		private String name = "";
		private long buy;
		private long sell;
		private long tax;
		@SerializedName("margin_net")
		private long marginNet;
		@SerializedName("roi_net")
		private double roiNet;
		private long qty;
		@SerializedName("est_day_profit")
		private long estDayProfit;
		private String regime = "";
		private String trend = "none";
		private long vol24h;
		private long limit;
		@SerializedName("win_rate")
		private double winRate;
		@SerializedName("trips_per_day")
		private double tripsPerDay;
		private List<String> reasons = new ArrayList<>();
	}
}
