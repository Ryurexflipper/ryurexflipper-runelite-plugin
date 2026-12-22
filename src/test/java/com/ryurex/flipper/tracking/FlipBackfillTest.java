package com.ryurex.flipper.tracking;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.google.gson.Gson;
import com.ryurex.flipper.api.FlipsResult;
import java.util.List;
import org.junit.Test;

public class FlipBackfillTest
{
	@Test
	public void onlyRealUnsentFlipsAreCandidatesAndMarkingRemovesThem()
	{
		FlipLog log = new FlipLog(new Gson());
		log.record("rl1", 1696, 1000, 677, 787, 95_000, 100);   // real flip
		log.record("", 4151, 4, 1_500_000, 1_600_000, 272_000, 90); // developer simulator: no account
		log.record("rl1", 0, 5, 10, 20, 1, 80);                  // junk: no item
		List<FlipLog.Flip> todo = log.unsent(500);
		assertEquals(1, todo.size());
		assertEquals(1696, todo.get(0).itemId);
		log.markSent(todo);
		assertTrue(log.unsent(500).isEmpty());
	}

	@Test
	public void batchIsCapped()
	{
		FlipLog log = new FlipLog(new Gson());
		for (int i = 0; i < 10; i++)
		{
			log.record("rl1", 100 + i, 1, 10, 20, 5, 1000 + i);
		}
		assertEquals(3, log.unsent(3).size());
	}

	@Test
	public void messageSaysWhenTheServerKeptFlipsOffTheLeaderboard()
	{
		Gson gson = new Gson();
		FlipsResult ok = gson.fromJson("{\"imported\":3,\"skipped\":1,\"leaderboard\":{\"eligible\":true,\"reason\":\"\"}}", FlipsResult.class);
		assertEquals("3 flip(s) uploaded, 1 already there", FlipBackfill.describe(ok));
		FlipsResult old = gson.fromJson("{\"imported\":2,\"skipped\":0}", FlipsResult.class);   // an older server says nothing
		assertEquals("2 flip(s) uploaded, 0 already there", FlipBackfill.describe(old));
		FlipsResult local = gson.fromJson(
			"{\"imported\":4,\"skipped\":0,\"leaderboard\":{\"eligible\":false,\"reason\":\"7 of 9 trades are not in your list\"}}",
			FlipsResult.class);
		String line = FlipBackfill.describe(local);
		assertTrue(line.startsWith("4 flip(s) uploaded"));
		assertTrue(line.contains("local only") && line.contains("7 of 9"));
	}
}
