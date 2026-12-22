package com.ryurex.flipper.api;

import com.google.gson.annotations.SerializedName;
import java.util.ArrayList;
import java.util.List;
import lombok.Data;

@Data
public class TrackingPage
{
	private List<FlipRow> rows = new ArrayList<>();
	private Summary summary = new Summary();

	@Data
	public static class Summary
	{
		private int count;
		@SerializedName("open_count")
		private int openCount;
		@SerializedName("closed_count")
		private int closedCount;
		@SerializedName("total_profit")
		private long totalProfit;
		@SerializedName("avg_roi")
		private double avgRoi;
	}
}
