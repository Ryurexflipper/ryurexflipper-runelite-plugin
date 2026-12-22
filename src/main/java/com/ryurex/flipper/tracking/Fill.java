package com.ryurex.flipper.tracking;

import com.google.gson.annotations.SerializedName;
import com.ryurex.flipper.api.WorldContext;
import lombok.AllArgsConstructor;
import lombok.Value;

/** One batch of items bought or sold, as sent to the server. {@code uuid} makes a re-send harmless. */
@Value
@AllArgsConstructor
public class Fill
{
	String uuid;
	String account;
	int slot;
	@SerializedName("item_id")
	int itemId;
	/** "buy" or "sell". */
	String side;
	int qty;
	/** Average price per item for this fill, before GE tax. */
	long price;
	/** Unix seconds. */
	long ts;
	/** True when the fill was found while the game was replaying slot state right after login. */
	@SerializedName("login_burst")
	boolean loginBurst;
	/** "main" or "hc": which economy the fill happened in, so the server checks it against the right prices. */
	String world;

	public Fill(String uuid, String account, int slot, int itemId, String side, int qty, long price, long ts,
		boolean loginBurst)
	{
		this(uuid, account, slot, itemId, side, qty, price, ts, loginBurst, WorldContext.worldOf(account));
	}
}
