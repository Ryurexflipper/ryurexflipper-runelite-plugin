package com.ryurex.flipper.tracking;

import com.ryurex.flipper.api.ApiResult;
import com.ryurex.flipper.api.MarketPage;
import com.ryurex.flipper.api.MarketRow;
import com.ryurex.flipper.api.RyurexApiClient;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import javax.inject.Inject;
import javax.inject.Singleton;
import net.runelite.api.GrandExchangeOfferState;

/**
 * What is in the 8 Grand Exchange slots right now, plus the current Ryurex price for each item in them.
 * Display only: it is filled from game events whether or not offer sync is on, and it never sends your offers.
 */
@Singleton
public class SlotBoard
{
	public static final int SLOTS = 8;
	private static final long PRICE_MAX_AGE_MS = 60_000;
	/** An item that was asked for but came back without a row is asked for again no sooner than this. */
	static final long RETRY_MISSING_MS = 10_000;

	/** How prices are fetched: query parameters in, result out (the real one is the Ryurex API client). */
	interface Fetcher
	{
		void fetch(Map<String, String> query, Consumer<ApiResult<MarketPage>> callback);
	}

	private final Fetcher fetcher;
	private final FlipLog flipLog;
	private final OfferSnapshot[] slots = new OfferSnapshot[SLOTS];
	/** When each slot last changed (offer placed or more bought/sold), unix ms. */
	private final long[] changedAt = new long[SLOTS];
	/** When each slot's current offer was first seen (placed, or first noticed at login), unix ms. */
	private final long[] startedAt = new long[SLOTS];
	private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
	private volatile Map<Integer, MarketRow> prices = Collections.emptyMap();
	private volatile long pricesAtMs;
	private boolean inFlight;
	/** What the last request asked for, and when. Guarded by this. */
	private Set<Integer> requested = Collections.emptySet();
	private long requestedAtMs;
	private final LongSupplier clock;

	@Inject
	public SlotBoard(RyurexApiClient api, FlipLog flipLog)
	{
		this((q, cb) -> api.get("api/v1/plugin/market", q, "", MarketPage.class, cb), flipLog, System::currentTimeMillis);
	}

	SlotBoard(Fetcher fetcher, FlipLog flipLog, LongSupplier clock)
	{
		this.fetcher = fetcher;
		this.flipLog = flipLog;
		this.clock = clock;
	}

	public void addListener(Runnable l)
	{
		listeners.add(l);
	}

	public void removeListener(Runnable l)
	{
		listeners.remove(l);
	}

	/** Called for every slot change. EMPTY clears the slot. */
	public void update(int slot, OfferSnapshot offer)
	{
		if (slot < 0 || slot >= SLOTS)
		{
			return;
		}
		synchronized (slots)
		{
			OfferSnapshot before = slots[slot];
			boolean emptied = offer == null || offer.getState() == GrandExchangeOfferState.EMPTY;
			if (!emptied && (before == null || before.getItemId() != offer.getItemId()
				|| before.getTotalQuantity() != offer.getTotalQuantity() || before.getPrice() != offer.getPrice()))
			{
				startedAt[slot] = System.currentTimeMillis();   // a different offer: the timer starts again
			}
			if (before == null || offer == null || before.getQuantitySold() != offer.getQuantitySold()
				|| before.getState() != offer.getState() || before.getPrice() != offer.getPrice())
			{
				changedAt[slot] = System.currentTimeMillis();
			}
			slots[slot] = offer == null || offer.getState() == GrandExchangeOfferState.EMPTY ? null : offer;
		}
		fire();
		refreshPrices(false);
	}

	public void clear()
	{
		synchronized (slots)
		{
			for (int i = 0; i < SLOTS; i++)
			{
				slots[i] = null;
			}
		}
		fire();
	}

	/** Seconds since the offer in this slot was placed (or first seen); 0 when empty. */
	public long ageSeconds(int slot)
	{
		synchronized (slots)
		{
			return slots[slot] == null || startedAt[slot] == 0 ? 0 : Math.max(0, (System.currentTimeMillis() - startedAt[slot]) / 1000);
		}
	}

	/** Minutes since this slot last made progress; 0 when empty. */
	public long idleMinutes(int slot)
	{
		synchronized (slots)
		{
			return slots[slot] == null || changedAt[slot] == 0 ? 0 : (System.currentTimeMillis() - changedAt[slot]) / 60_000;
		}
	}

	public OfferSnapshot get(int slot)
	{
		synchronized (slots)
		{
			return slots[slot];
		}
	}

	/** Current market row for an item in a slot, or null when not loaded yet. */
	public MarketRow price(int itemId)
	{
		return prices.get(itemId);
	}

	/**
	 * Reload prices for the items in the slots. Goes ahead when forced, when an item in a slot was never asked for,
	 * when prices are over a minute old, or when an item that was asked for came back without a row and the retry
	 * pause is over. Never runs two requests at once.
	 */
	public void refreshPrices(boolean force)
	{
		Set<Integer> ids = new LinkedHashSet<>();
		synchronized (slots)
		{
			for (OfferSnapshot s : slots)
			{
				if (s != null)
				{
					ids.add(s.getItemId());
				}
			}
		}
		if (ids.isEmpty())
		{
			return;
		}
		Map<Integer, MarketRow> have = prices;
		boolean missing = false;
		for (int id : ids)
		{
			missing |= !have.containsKey(id);
		}
		synchronized (this)
		{
			if (inFlight)
			{
				return;   // the response handler asks again for anything this request did not cover
			}
			long now = clock.getAsLong();
			boolean unasked = !requested.containsAll(ids);
			boolean pauseOver = now - requestedAtMs >= RETRY_MISSING_MS;   // never ask again right after a request
			boolean stale = pricesAtMs > 0 && now - pricesAtMs >= PRICE_MAX_AGE_MS && pauseOver;
			boolean retryDue = missing && pauseOver;
			if (!force && !unasked && !stale && !retryDue)
			{
				return;
			}
			inFlight = true;
			requested = new LinkedHashSet<>(ids);
			requestedAtMs = now;
		}
		StringBuilder csv = new StringBuilder();
		for (int id : ids)
		{
			csv.append(csv.length() == 0 ? "" : ",").append(id);
		}
		Map<String, String> q = new HashMap<>();
		q.put("ids", csv.toString());
		q.put("limit", "20");
		fetcher.fetch(q, r ->
		{
			synchronized (this)
			{
				inFlight = false;
			}
			if (!r.isOk())
			{
				return;   // the overlay asks again after the retry pause
			}
			// keep rows already known (a response only covers what it asked for)
			Map<Integer, MarketRow> m = new HashMap<>(prices);
			for (MarketRow row : r.getValue().getRows())
			{
				m.put(row.getId(), row);
				flipLog.learn(row.getId(), row.getName());
			}
			prices = m;
			pricesAtMs = clock.getAsLong();
			fire();
			// A slot that filled while this request ran was skipped: ask now for what it did not cover.
			refreshPrices(false);
		});
	}

	private void fire()
	{
		for (Runnable l : listeners)
		{
			l.run();
		}
	}
}
