package com.ryurex.flipper.api;

import com.google.gson.annotations.SerializedName;
import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/** One tab of the website's Intelligence page, trimmed for the sidebar. */
@Data
public class IntelPage
{
	private String tab = "";
	private int total;
	private int offset;
	@SerializedName("generated_at")
	private long generatedAt;
	private List<Row> rows = new ArrayList<>();

	@Data
	public static class Requirement
	{
		private String skill = "";
		private int level;
	}

	@Data
	public static class Part
	{
		private int id;
		private String name = "";
		private int qty = 1;
	}

	@Data
	public static class Row
	{
		private String key = "";
		private String name = "";
		/** Name with the recipe direction, e.g. "Prayer potion (3>4)". */
		private String label = "";
		/** Recipe lines in order: what to buy, what to make, what to sell. */
		private List<String> steps = new ArrayList<>();
		/** Every item the recipe touches, so each can be opened in the Item tab. */
		private List<Part> items = new ArrayList<>();
		/** What you buy and what you make, per run, when the recipe can be tracked. */
		private List<Part> inputs = new ArrayList<>();
		private List<Part> outputs = new ArrayList<>();
		/** Skill level needed to do this, or null when none. */
		private Requirement requires;
		@SerializedName("item_id")
		private int itemId;
		/** Profit per craft / alch / set, after GE tax. */
		private long profit;
		private double roi;
		private long buy;
		private long sell;
		private String note = "";
		/** bull, bear, side or none. */
		private String trend = "none";
	}
}
