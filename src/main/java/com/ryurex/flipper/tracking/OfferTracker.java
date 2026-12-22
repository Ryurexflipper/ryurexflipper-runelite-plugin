package com.ryurex.flipper.tracking;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Supplier;
import net.runelite.api.GrandExchangeOfferState;

/**
 * Turns Grand Exchange slot updates into fills. Pure logic: no client, no network, no disk.
 *
 * The game reports the running total of an offer (items sold so far, gold spent so far). A fill is the
 * difference to what we saw last time. Rules:
 * - The same update twice gives a difference of zero, so it never produces a second fill.
 * - Right after login the game replays every slot. With nothing remembered for a slot we adopt its current
 *   totals as the baseline instead of reporting items that were traded before tracking started.
 * - EMPTY is only believed while logged in; during login the game also sends EMPTY for slots that are not.
 * - Totals that go backwards mean we missed something; we re-baseline and report nothing.
 */
public final class OfferTracker
{
	public static final int SLOTS = 8;

	/** What we remember about one slot. Public fields so Gson can store it. */
	public static final class SlotState
	{
		public int itemId;
		public boolean buy;
		public int sold;
		public long spent;

		SlotState(int itemId, boolean buy, int sold, long spent)
		{
			this.itemId = itemId;
			this.buy = buy;
			this.sold = sold;
			this.spent = spent;
		}
	}

	private final String account;
	private final Supplier<String> uuids;
	private final SlotState[] slots = new SlotState[SLOTS];

	public OfferTracker(String account, Supplier<String> uuids)
	{
		this.account = account;
		this.uuids = uuids;
	}

	public List<Fill> onOffer(int slot, OfferSnapshot o, boolean loggedIn, boolean loginBurst, long nowSeconds)
	{
		if (slot < 0 || slot >= SLOTS || o == null)
		{
			return Collections.emptyList();
		}
		GrandExchangeOfferState state = o.getState();
		if (state == GrandExchangeOfferState.EMPTY)
		{
			if (loggedIn)
			{
				slots[slot] = null;
			}
			return Collections.emptyList();
		}
		if (o.getItemId() <= 0)
		{
			return Collections.emptyList();
		}
		boolean buy = isBuy(state);
		SlotState saved = slots[slot];
		boolean sameOffer = saved != null && saved.itemId == o.getItemId() && saved.buy == buy;
		if (!sameOffer)
		{
			if (loginBurst)
			{
				// Existing offer seen for the first time: its earlier fills happened before we were watching.
				slots[slot] = new SlotState(o.getItemId(), buy, o.getQuantitySold(), o.getSpent());
				return Collections.emptyList();
			}
			saved = new SlotState(o.getItemId(), buy, 0, 0);
			slots[slot] = saved;
		}

		int qty = o.getQuantitySold() - saved.sold;
		long gold = o.getSpent() - saved.spent;
		if (qty < 0 || gold < 0)
		{
			saved.sold = o.getQuantitySold();
			saved.spent = o.getSpent();
			return Collections.emptyList();
		}
		if (qty == 0)
		{
			return Collections.emptyList();
		}
		long price = Math.round((double) gold / qty);
		saved.sold = o.getQuantitySold();
		saved.spent = o.getSpent();
		if (price <= 0)
		{
			return Collections.emptyList();
		}
		List<Fill> out = new ArrayList<>(1);
		out.add(new Fill(uuids.get(), account, slot, o.getItemId(), buy ? "buy" : "sell", qty, price, nowSeconds, loginBurst));
		return out;
	}

	static boolean isBuy(GrandExchangeOfferState s)
	{
		return s == GrandExchangeOfferState.BUYING || s == GrandExchangeOfferState.BOUGHT
			|| s == GrandExchangeOfferState.CANCELLED_BUY;
	}

	/** Copy of the remembered slots (null entries = empty), for saving to disk. */
	public SlotState[] exportState()
	{
		SlotState[] copy = new SlotState[SLOTS];
		for (int i = 0; i < SLOTS; i++)
		{
			SlotState s = slots[i];
			copy[i] = s == null ? null : new SlotState(s.itemId, s.buy, s.sold, s.spent);
		}
		return copy;
	}

	public void restore(SlotState[] saved)
	{
		for (int i = 0; i < SLOTS; i++)
		{
			SlotState s = saved != null && i < saved.length ? saved[i] : null;
			slots[i] = s == null ? null : new SlotState(s.itemId, s.buy, s.sold, s.spent);
		}
	}
}
