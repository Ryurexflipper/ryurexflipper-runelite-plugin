package com.ryurex.flipper.tracking;

import com.google.gson.Gson;
import com.ryurex.flipper.api.ApiResult;
import com.ryurex.flipper.api.MarketPage;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import net.runelite.api.GrandExchangeOfferState;
import org.junit.Test;
import static org.junit.Assert.*;

public class SlotBoardTest
{
	private static final Gson GSON = new Gson();

	/** A fetcher that holds each request until the test answers it, like a slow network. */
	private static final class Held implements SlotBoard.Fetcher
	{
		final List<String> asked = new ArrayList<>();
		final List<Consumer<ApiResult<MarketPage>>> pending = new ArrayList<>();

		@Override
		public void fetch(Map<String, String> query, Consumer<ApiResult<MarketPage>> callback)
		{
			asked.add(query.get("ids"));
			pending.add(callback);
		}

		/** Answer the oldest request with rows for the given ids (a missing id is simply not in the answer). */
		void answer(int... ids)
		{
			StringBuilder rows = new StringBuilder();
			for (int id : ids)
			{
				rows.append(rows.length() == 0 ? "" : ",").append("{\"id\":").append(id).append(",\"name\":\"Item ").append(id)
					.append("\",\"buy\":100,\"sell\":110}");
			}
			MarketPage page = GSON.fromJson("{\"rows\":[" + rows + "]}", MarketPage.class);
			pending.remove(0).accept(ApiResult.ok(page, 200));
		}

		void fail()
		{
			pending.remove(0).accept(ApiResult.fail(ApiResult.Status.OFFLINE, 0, "offline"));
		}
	}

	private static OfferSnapshot offer(int item)
	{
		return new OfferSnapshot(GrandExchangeOfferState.BUYING, item, 0, 10, 100, 0);
	}

	private final AtomicLong now = new AtomicLong(1_000_000);
	private final Held held = new Held();
	private final SlotBoard board = new SlotBoard(held, new FlipLog(GSON), now::get);

	@Test
	public void secondSlotFilledWhileFirstRequestRunsStillGetsItsPrice()
	{
		board.update(0, offer(1698));           // ruby amulet: its request starts
		board.update(1, offer(1700));           // diamond amulet arrives while that request is still running
		assertEquals(1, held.asked.size());
		held.answer(1698);                      // the answer only covers the ruby amulet
		assertNotNull(board.price(1698));
		assertEquals("asks again at once for the slot it skipped", 2, held.asked.size());
		assertEquals("1698,1700", held.asked.get(1));
		held.answer(1698, 1700);
		assertNotNull(board.price(1700));
	}

	@Test
	public void earlierRowsSurviveAnAnswerThatCoversOnlyPartOfTheSlots()
	{
		board.update(0, offer(1698));
		held.answer(1698);
		board.update(1, offer(1700));
		held.answer(1700);
		assertNotNull(board.price(1698));
		assertNotNull(board.price(1700));
	}

	@Test
	public void anItemTheServerDoesNotKnowIsRetriedOnlyAfterThePause()
	{
		board.update(0, offer(1698));
		held.answer();                          // answered, but with no rows at all
		assertEquals(1, held.asked.size());
		for (int i = 0; i < 50; i++)
		{
			board.refreshPrices(false);         // the overlay asks every frame while it shows "loading"
		}
		assertEquals("no hammering inside the pause", 1, held.asked.size());
		now.addAndGet(SlotBoard.RETRY_MISSING_MS);
		board.refreshPrices(false);
		assertEquals(2, held.asked.size());
		board.refreshPrices(false);
		assertEquals("one request at a time", 2, held.asked.size());
	}

	@Test
	public void aFailedRequestIsRetriedAfterThePauseNotInALoop()
	{
		board.update(0, offer(1698));
		held.fail();
		board.refreshPrices(false);
		assertEquals(1, held.asked.size());
		now.addAndGet(SlotBoard.RETRY_MISSING_MS);
		board.refreshPrices(false);
		assertEquals(2, held.asked.size());
	}

	@Test
	public void freshPricesAreNotReloadedBeforeAMinute()
	{
		board.update(0, offer(1698));
		held.answer(1698);
		now.addAndGet(30_000);
		board.refreshPrices(false);
		assertEquals(1, held.asked.size());
		now.addAndGet(31_000);
		board.refreshPrices(false);
		assertEquals(2, held.asked.size());
	}
}
