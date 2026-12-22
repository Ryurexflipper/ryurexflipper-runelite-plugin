package com.ryurex.flipper.tracking;

import com.google.gson.Gson;
import com.ryurex.flipper.api.MarketRow;
import java.util.HashMap;
import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.*;

public class AlertBookTest
{
	private static Map<Integer, MarketRow> prices(long buy, long sell, long margin)
	{
		MarketRow m = new MarketRow();
		m.setId(7);
		m.setBuy(buy);
		m.setSell(sell);
		m.setMarginNet(margin);
		Map<Integer, MarketRow> map = new HashMap<>();
		map.put(7, m);
		return map;
	}

	@Test
	public void buyBelowFiresOnceThenRearmsAfterItClears()
	{
		AlertBook book = new AlertBook(new Gson());
		book.start(null);
		book.set(7, "Thing", AlertBook.BUY_BELOW, 1000);
		assertTrue(book.due(prices(1200, 1300, 5)).isEmpty());
		assertEquals(1, book.due(prices(990, 1300, 5)).size());
		assertTrue("must not repeat while it holds", book.due(prices(980, 1300, 5)).isEmpty());
		assertTrue(book.due(prices(1100, 1300, 5)).isEmpty());
		assertEquals("fires again on the next crossing", 1, book.due(prices(950, 1300, 5)).size());
	}

	@Test
	public void sellAboveAndMarginKinds()
	{
		AlertBook book = new AlertBook(new Gson());
		book.start(null);
		book.set(7, "Thing", AlertBook.SELL_ABOVE, 2000);
		assertTrue(book.due(prices(1000, 1999, 0)).isEmpty());
		assertEquals(1, book.due(prices(1000, 2000, 0)).size());
		book.set(7, "Thing", AlertBook.MARGIN_ABOVE, 500);
		assertTrue(book.due(prices(1000, 2000, 499)).isEmpty());
		assertEquals(1, book.due(prices(1000, 2000, 500)).size());
	}

	@Test
	public void missingPriceNeverFires()
	{
		AlertBook book = new AlertBook(new Gson());
		book.start(null);
		book.set(7, "Thing", AlertBook.BUY_BELOW, 1000);
		assertTrue(book.due(new HashMap<>()).isEmpty());
	}
}
