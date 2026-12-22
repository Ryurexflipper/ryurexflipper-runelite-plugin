package com.ryurex.flipper.api;

import com.google.gson.annotations.SerializedName;
import java.util.ArrayList;
import java.util.List;
import lombok.Data;

@Data
public class MarketPage
{
	private int total;
	private int offset;
	@SerializedName("built_at")
	private long builtAt;
	private List<MarketRow> rows = new ArrayList<>();
}
