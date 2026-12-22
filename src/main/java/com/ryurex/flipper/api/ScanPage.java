package com.ryurex.flipper.api;

import com.google.gson.annotations.SerializedName;
import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/** Result of GET /api/v1/plugin/scan: dumps, dips, snipe candidates or market movers. */
@Data
public class ScanPage
{
	private String kind = "";
	private int total;
	private int offset;
	private String summary = "";
	private List<Row> rows = new ArrayList<>();

	@Data
	public static class Row
	{
		private int id;
		private String name = "";
		private long buy;
		private long sell;
		private long limit;
		@SerializedName("margin_net")
		private long marginNet;
		@SerializedName("roi_net")
		private double roiNet;
		/** GE tax paid per item when selling. */
		private long tax;
		@SerializedName("vol24h")
		private long volume;
		private String trend = "none";
		private String grade = "";
		/** The average price it is compared with. */
		private long ref;
		@SerializedName("change_pct")
		private double changePct;
		/** Profit per item after tax if it goes back to the average (snipes: the current margin). */
		@SerializedName("est_profit")
		private long estProfit;
		private String note = "";
	}
}
