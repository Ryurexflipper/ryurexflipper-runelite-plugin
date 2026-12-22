package com.ryurex.flipper.tracking;

import com.google.gson.Gson;
import com.ryurex.flipper.RyurexFlipperConfig;
import com.ryurex.flipper.api.ApiResult;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import net.runelite.api.GrandExchangeOfferState;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import static org.junit.Assert.*;

public class OfferSyncTest
{
	/** Runs submitted tasks inline so the test is deterministic; scheduled retries never fire. */
	private static class InlineExecutor extends ScheduledThreadPoolExecutor
	{
		InlineExecutor()
		{
			super(1);
		}

		@Override
		public void execute(Runnable r)
		{
			r.run();
		}
	}

	private static class MemoryStore implements StateStore
	{
		final Map<String, String> files = new HashMap<>();

		@Override
		public String read(String name) throws IOException
		{
			return files.get(name);
		}

		@Override
		public void write(String name, String content) throws IOException
		{
			files.put(name, content);
		}
	}

	private static class FakeSender implements TransactionQueue.Sender
	{
		final List<List<Fill>> batches = new ArrayList<>();
		ApiResult<OffersResult> answer = ApiResult.ok(new OffersResult(), 200);

		@Override
		public void send(List<Fill> batch, Consumer<ApiResult<OffersResult>> callback)
		{
			batches.add(batch);
			callback.accept(answer);
		}
	}

	private InlineExecutor executor;
	private FakeSender sender;
	private MemoryStore store;
	private final AtomicInteger ids = new AtomicInteger();
	private boolean syncOn;
	private boolean offersOn;
	private boolean connected;

	@Before
	public void setUp()
	{
		executor = new InlineExecutor();
		sender = new FakeSender();
		store = new MemoryStore();
		syncOn = true;
		offersOn = true;
		connected = true;
	}

	@After
	public void tearDown()
	{
		executor.shutdownNow();
	}

	private OfferSync newSync()
	{
		RyurexFlipperConfig cfg = new RyurexFlipperConfig()
		{
			@Override
			public boolean syncEnabled()
			{
				return syncOn;
			}

			@Override
			public boolean sendOffers()
			{
				return offersOn;
			}
		};
		OfferSync s = new OfferSync(sender, cfg, () -> connected, null, new Gson(), executor,
			() -> 1_700_000_000L, () -> "uuid-" + ids.incrementAndGet() + "-xxxxxxxx");
		s.start(store);
		return s;
	}

	private static OfferSnapshot buying(int sold, long spent)
	{
		return new OfferSnapshot(GrandExchangeOfferState.BUYING, 4151, sold, 10, 1000, spent);
	}

	@Test
	public void sendsFillAndEmptiesQueue()
	{
		OfferSync s = newSync();
		s.ingest("a1", 0, buying(0, 0), true, false);
		s.ingest("a1", 0, buying(4, 4000), true, false);
		assertEquals(1, sender.batches.size());
		Fill f = sender.batches.get(0).get(0);
		assertEquals(4, f.getQty());
		assertEquals(1000, f.getPrice());
		assertEquals("a1", f.getAccount());
		assertEquals(0, s.getStatus().getQueued());
		assertEquals(1, s.getStatus().getSentTotal());
	}

	@Test
	public void nothingQueuedOrSentWhenOfferSendingIsOff()
	{
		offersOn = false;
		OfferSync s = newSync();
		s.ingest("a1", 0, buying(0, 0), true, false);
		s.ingest("a1", 0, buying(4, 4000), true, false);
		assertTrue(sender.batches.isEmpty());
		assertEquals(0, s.getStatus().getQueued());
		assertTrue(store.files.isEmpty());
	}

	@Test
	public void turningItOnLaterDoesNotReportOldProgress()
	{
		offersOn = false;
		OfferSync s = newSync();
		s.ingest("a1", 0, buying(0, 0), true, false);
		s.ingest("a1", 0, buying(4, 4000), true, false);
		offersOn = true;
		s.ingest("a1", 0, buying(4, 4000), true, false);
		assertTrue(sender.batches.isEmpty());
		s.ingest("a1", 0, buying(6, 6000), true, false);
		assertEquals(2, sender.batches.get(0).get(0).getQty());
	}

	@Test
	public void failedSendKeepsFillsAndRetriesLater()
	{
		sender.answer = ApiResult.fail(ApiResult.Status.OFFLINE, 0, "Cannot reach server");
		OfferSync s = newSync();
		s.ingest("a1", 0, buying(0, 0), true, false);
		s.ingest("a1", 0, buying(4, 4000), true, false);
		assertEquals(1, s.getStatus().getQueued());
		assertTrue(store.files.get("queue.json").contains("uuid-"));
		// recovery: next poke resends the same fill (same uuid) and clears it
		sender.answer = ApiResult.ok(new OffersResult(), 200);
		s.poke();
		assertEquals(2, sender.batches.size());
		assertEquals(sender.batches.get(0).get(0).getUuid(), sender.batches.get(1).get(0).getUuid());
		assertEquals(0, s.getStatus().getQueued());
	}

	@Test
	public void rejectedKeyKeepsFillsAndDoesNotSpinRetry()
	{
		sender.answer = ApiResult.fail(ApiResult.Status.UNAUTHORIZED, 401, "API key rejected");
		OfferSync s = newSync();
		s.ingest("a1", 0, buying(0, 0), true, false);
		s.ingest("a1", 0, buying(4, 4000), true, false);
		assertEquals(1, sender.batches.size());
		assertEquals(1, s.getStatus().getQueued());
		assertEquals("Key rejected", s.getStatus().getMessage());
		assertTrue(executor.getQueue().isEmpty());
	}

	@Test
	public void notConnectedHoldsFillsUntilLinked()
	{
		connected = false;
		OfferSync s = newSync();
		s.ingest("a1", 0, buying(0, 0), true, false);
		s.ingest("a1", 0, buying(4, 4000), true, false);
		assertTrue(sender.batches.isEmpty());
		assertEquals(1, s.getStatus().getQueued());
		connected = true;
		s.poke();
		assertEquals(1, sender.batches.size());
	}

	@Test
	public void unsentFillsAndSlotMemorySurviveARestart()
	{
		connected = false;
		OfferSync first = newSync();
		first.ingest("a1", 0, buying(0, 0), true, false);
		first.ingest("a1", 0, buying(4, 4000), true, false);
		first.stop();

		connected = true;
		OfferSync second = newSync();
		assertEquals(0, second.getStatus().getQueued()); // saved fill was sent on start
		assertEquals(1, sender.batches.size()); // resent on start
		// the same totals again must not become a second fill
		second.ingest("a1", 0, buying(4, 4000), true, true);
		assertEquals(1, sender.batches.size());
		second.ingest("a1", 0, buying(5, 5000), true, false);
		assertEquals(2, sender.batches.size());
		assertEquals(1, sender.batches.get(1).get(0).getQty());
	}

	@Test
	public void accountIdIsAnonymousAndValidForTheServer()
	{
		String id = OfferSync.accountId("secretProfileKey123");
		assertTrue(id.matches("^[A-Za-z0-9_-]{1,64}$"));
		assertFalse(id.contains("secret"));
		assertEquals(id, OfferSync.accountId("secretProfileKey123"));
		assertNotEquals(id, OfferSync.accountId("other"));
	}
}
