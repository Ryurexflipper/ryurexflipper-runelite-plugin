package com.ryurex.flipper;

import com.ryurex.flipper.api.RyurexApiClient;
import com.ryurex.flipper.tracking.OfferSync;
import java.util.Collections;
import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.*;

public class F2pOnlyTest
{
	@Test
	public void freeToPlayFilterAppliesToTheThreeListRoutesOnly()
	{
		assertTrue(RyurexApiClient.isListRoute("api/v1/plugin/market"));
		assertTrue(RyurexApiClient.isListRoute("/api/v1/plugin/picks"));
		assertTrue(RyurexApiClient.isListRoute("api/v1/plugin/scan"));
		assertFalse(RyurexApiClient.isListRoute("api/v1/plugin/offers"));
		assertFalse(RyurexApiClient.isListRoute("api/v1/plugin/item"));
		assertFalse(RyurexApiClient.isListRoute(null));
	}

	@Test
	public void offersBodyCarriesTheFlag()
	{
		Map<String, Object> on = OfferSync.offersBody(Collections.emptyList(), true);
		assertEquals(Boolean.TRUE, on.get("f2p"));
		assertEquals(Collections.emptyList(), on.get("transactions"));
		assertEquals(Boolean.FALSE, OfferSync.offersBody(Collections.emptyList(), false).get("f2p"));
	}
}
