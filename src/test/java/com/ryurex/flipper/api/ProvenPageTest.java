package com.ryurex.flipper.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.google.gson.Gson;
import org.junit.Test;

public class ProvenPageTest
{
	@Test
	public void readsTheEngineBody()
	{
		String json = "{\"status\":\"ok\",\"rule\":\"strict\",\"evidenceDays\":4.5,\"itemsTracked\":68,\"itemsProven\":1,"
			+ "\"items\":[{\"itemId\":5972,\"name\":\"Pineapple\",\"trips\":61,\"winRate\":1.0,\"fillRatio\":0.9,"
			+ "\"meanPerTripGp\":138864,\"lowerBoundPerTrip\":131799,\"profitPerSlotHourGp\":1351591,\"spanDays\":4.2,\"medianHoldSec\":184,\"proven\":true}]}";
		ProvenPage page = new Gson().fromJson(json, ProvenPage.class);
		assertEquals(1, page.getItemsProven());
		ProvenPage.Item item = page.getItems().get(0);
		assertEquals("Pineapple", item.getName());
		assertEquals(131799L, item.getLowerBoundPerTrip());
		assertEquals(1351591L, item.getProfitPerSlotHour());
	}

	@Test
	public void emptyBodyGivesAnEmptyList()
	{
		ProvenPage page = new Gson().fromJson("{\"status\":\"ok\"}", ProvenPage.class);
		assertTrue(page.getItems().isEmpty());
	}
}
