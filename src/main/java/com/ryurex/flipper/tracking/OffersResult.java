package com.ryurex.flipper.tracking;

import com.google.gson.annotations.SerializedName;
import lombok.Data;

/** Server answer to POST /api/v1/plugin/offers. */
@Data
public class OffersResult
{
	private int accepted;
	private int duplicates;
	/** The server lists each refused fill with a reason, so this is a list, not a count. */
	private java.util.List<java.util.Map<String, Object>> rejected = new java.util.ArrayList<>();
	@SerializedName("flips_closed")
	private int flipsClosed;
}
