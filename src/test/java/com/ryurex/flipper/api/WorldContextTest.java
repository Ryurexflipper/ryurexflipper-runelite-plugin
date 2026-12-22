package com.ryurex.flipper.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.ryurex.flipper.tracking.Fill;
import org.junit.After;
import org.junit.Test;

public class WorldContextTest
{
	@After
	public void reset()
	{
		WorldContext.setHardcore(false);
	}

	@Test
	public void defaultsToMainAndLeavesAccountsAlone()
	{
		assertFalse(WorldContext.isHardcore());
		assertEquals("main", WorldContext.world());
		assertEquals("rlabc", WorldContext.scopedAccount("rlabc"));
	}

	@Test
	public void hardcoreScopesTheAccountOnce()
	{
		WorldContext.setHardcore(true);
		assertEquals("hc", WorldContext.world());
		assertEquals("rlabc__hc", WorldContext.scopedAccount("rlabc"));
		assertEquals("rlabc__hc", WorldContext.scopedAccount("rlabc__hc"));
		assertEquals("hc", WorldContext.worldOf("rlabc__hc"));
		assertEquals("main", WorldContext.worldOf("rlabc"));
	}

	@Test
	public void fillCarriesTheWorldOfItsAccount()
	{
		assertEquals("main", new Fill("u", "rlabc", 0, 4151, "buy", 1, 100L, 1L, false).getWorld());
		assertEquals("hc", new Fill("u", "rlabc__hc", 0, 4151, "buy", 1, 100L, 1L, false).getWorld());
	}

	@Test
	public void onlyPriceRoutesTakeAWorld()
	{
		assertTrue(WorldContext.isWorldRoute("api/v1/plugin/market"));
		assertTrue(WorldContext.isWorldRoute("api/v1/plugin/item"));
		assertFalse(WorldContext.isWorldRoute("api/v1/plugin/lists"));
		assertFalse(WorldContext.isWorldRoute("api/v1/plugin/slots"));
	}

	@Test
	public void olderServerAnswerIsNotTakenForHardcore()
	{
		assertTrue(WorldContext.answeredHardcore("{\"status\":\"ok\",\"world\":\"hc\",\"rows\":[]}"));
		assertTrue(WorldContext.answeredHardcore("{ \"world\" : \"hc\" }"));
		assertFalse(WorldContext.answeredHardcore("{\"status\":\"ok\",\"rows\":[]}"));
		assertFalse(WorldContext.answeredHardcore("{\"world\":\"main\"}"));
		assertTrue(WorldContext.wantsHardcore(okhttp3.HttpUrl.get("https://x.test/a?world=hc")));
		assertFalse(WorldContext.wantsHardcore(okhttp3.HttpUrl.get("https://x.test/a")));
	}
}
