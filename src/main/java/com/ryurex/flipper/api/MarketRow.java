package com.ryurex.flipper.api;

import com.google.gson.annotations.SerializedName;
import lombok.Data;

/** One dashboard row from GET /api/v1/plugin/market. buy = instasell (low), sell = instabuy (high). */
@Data
public class MarketRow
{
	private int id;
	private String name;
	private long buy;
	private long sell;
	private long margin;
	@SerializedName("margin_net")
	private long marginNet;
	@SerializedName("roi_net")
	private double roiNet;
	@SerializedName("vol24h")
	private long volume;
	private long limit;
	@SerializedName("potential_net")
	private long potentialNet;
	@SerializedName("high_alch")
	private long highAlch;
	/** Realistic profit for one 4 hour buy window: net margin x min(limit, share of the window's trades). */
	@SerializedName("exp_4h")
	private long exp4h;
	/** How many items one flipper can realistically fill in a 4 hour window. */
	private long fillable;
	/** Newest trade behind the quote is over 10 minutes old. */
	private boolean stale;
	/** Under 50 trades an hour on average. */
	private boolean thin;
	private boolean members;
	private long updated;
	private String trend;
	private String grade;
	private int score;
	/** Set only when a capital was sent: how many you can buy with it and the profit that makes. */
	@SerializedName("capital_qty")
	private long capitalQty;
	@SerializedName("capital_profit")
	private long capitalProfit;
}
