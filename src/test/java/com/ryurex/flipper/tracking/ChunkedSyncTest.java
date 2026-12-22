package com.ryurex.flipper.tracking;

import com.ryurex.flipper.api.ApiResult;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import static org.junit.Assert.*;

public class ChunkedSyncTest
{
	private static List<Integer> range(int n)
	{
		List<Integer> l = new ArrayList<>();
		for (int i = 0; i < n; i++)
		{
			l.add(i);
		}
		return l;
	}

	@Test
	public void splitsIntoChunks()
	{
		assertEquals(3, ChunkedSync.split(range(25), 10).size());
		assertEquals(5, ChunkedSync.split(range(25), 10).get(2).size());
	}

	@Test
	public void sendsAllChunksAndOnlyOneRunAtATime() throws Exception
	{
		ScheduledExecutorService ex = Executors.newScheduledThreadPool(1);
		try
		{
			ChunkedSync<Integer> cs = new ChunkedSync<>(ex, () -> 10, () -> 1);
			assertTrue(cs.tryClaim());
			assertFalse(cs.tryClaim());
			List<String> actions = new ArrayList<>();
			CountDownLatch latch = new CountDownLatch(1);
			AtomicReference<String> summary = new AtomicReference<>();
			cs.run("Blocklist", range(25), range(3), (a, items, cb) ->
			{
				synchronized (actions)
				{
					actions.add(a + ":" + items.size());
				}
				cb.accept(ApiResult.ok(new Object(), 200));
			}, null, s ->
			{
				summary.set(s);
				latch.countDown();
			});
			assertTrue(latch.await(15, TimeUnit.SECONDS));
			assertEquals("[add_many:10, add_many:10, add_many:5, remove_many:3]", actions.toString());
			assertEquals("sent 28/28", summary.get());
			assertFalse(cs.isRunning());
		}
		finally
		{
			ex.shutdownNow();
		}
	}

	@Test
	public void retriesOn429ThenStops() throws Exception
	{
		ScheduledExecutorService ex = Executors.newScheduledThreadPool(1);
		try
		{
			ChunkedSync<Integer> cs = new ChunkedSync<>(ex, () -> 10, () -> 1);
			assertTrue(cs.tryClaim());
			AtomicInteger calls = new AtomicInteger();
			CountDownLatch latch = new CountDownLatch(1);
			AtomicReference<String> summary = new AtomicReference<>();
			cs.run("Blocklist", range(5), new ArrayList<>(), (a, items, cb) ->
			{
				calls.incrementAndGet();
				cb.accept(ApiResult.rateLimited(429, "x", 1));
			}, null, s ->
			{
				summary.set(s);
				latch.countDown();
			});
			assertTrue(latch.await(15, TimeUnit.SECONDS));
			assertEquals(1 + ChunkedSync.MAX_RETRIES, calls.get());
			assertTrue(summary.get().contains("rate limit"));
			assertFalse(cs.isRunning());
		}
		finally
		{
			ex.shutdownNow();
		}
	}
}
