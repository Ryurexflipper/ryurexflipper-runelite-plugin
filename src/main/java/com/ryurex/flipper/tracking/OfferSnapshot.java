package com.ryurex.flipper.tracking;

import lombok.Value;
import net.runelite.api.GrandExchangeOfferState;

/** Plain copy of one Grand Exchange slot at one moment, so the tracking logic never touches game objects. */
@Value
public class OfferSnapshot
{
	GrandExchangeOfferState state;
	int itemId;
	int quantitySold;
	int totalQuantity;
	/** Offer price per item the player typed in (not the average fill price). */
	long price;
	/** Gold exchanged so far across all fills of this offer. */
	long spent;
}
