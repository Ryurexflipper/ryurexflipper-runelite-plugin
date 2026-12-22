package com.ryurex.flipper.tracking;

import lombok.Value;

/**
 * Compares the price of one open Grand Exchange offer with the current market and says whether it looks fine,
 * is being undercut, or is far enough off to be a typo. Pure maths, no game access, so it is easy to test.
 *
 * Flipper semantics: "buy" is the lowest price (what a buy offer should sit at), "sell" is the highest.
 */
@Value
public class SlotVerdict
{
	public enum Kind
	{
		/** Price is at or better than the market for getting filled. */
		COMPETITIVE,
		/** Price is slightly behind the market, so the offer fills slowly or not at all. */
		UNDERCUT,
		/** Price is far from the market (likely a typo or a stale offer). */
		CHECK
	}

	/** Offers further than this from the market are flagged as a possible typo. */
	public static final double FAR_RATIO = 0.05;
	/** Differences under this are treated as noise. */
	public static final double NOISE_RATIO = 0.003;

	Kind kind;
	/** Your price minus the market price on the side that matters, in gp (negative means below market). */
	long diff;
	/** Same difference as a fraction of the market price. */
	double ratio;

	/**
	 * @param buying true for a buy offer
	 * @param price your offer price per item
	 * @param marketBuy current lowest (buy) price
	 * @param marketSell current highest (sell) price
	 */
	public static SlotVerdict of(boolean buying, long price, long marketBuy, long marketSell)
	{
		long ref = buying ? marketBuy : marketSell;
		if (ref <= 0 || price <= 0)
		{
			return new SlotVerdict(Kind.COMPETITIVE, 0, 0);
		}
		long diff = price - ref;
		double ratio = (double) diff / ref;
		if (Math.abs(ratio) >= FAR_RATIO)
		{
			return new SlotVerdict(Kind.CHECK, diff, ratio);
		}
		// buy: paying at or above market fills; sell: asking at or below market fills
		boolean behind = buying ? ratio < -NOISE_RATIO : ratio > NOISE_RATIO;
		return new SlotVerdict(behind ? Kind.UNDERCUT : Kind.COMPETITIVE, diff, ratio);
	}

	/** Share of the offer already filled, 0 to 1. */
	public static double progress(int sold, int total)
	{
		return total <= 0 ? 0 : Math.max(0, Math.min(1, (double) sold / total));
	}
}
