package com.ryurex.flipper.api;

import com.google.gson.annotations.SerializedName;
import lombok.Data;

/** One tracked flip (same rows the website's Tracking page shows). */
@Data
public class FlipRow
{
	@SerializedName("source_id")
	private long sourceId;
	@SerializedName("item_id")
	private int itemId;
	private String name;
	private long buy;
	private long sell;
	private long qty;
	@SerializedName("profit_unit")
	private long profitUnit;
	@SerializedName("est_profit")
	private long estProfit;
	@SerializedName("roi_pct")
	private double roiPct;
	private String timeframe;
	private long ts;
	private String status;

	public boolean isOpen()
	{
		return !"closed".equalsIgnoreCase(status);
	}
}
