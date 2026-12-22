package com.ryurex.flipper.tracking;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.google.gson.Gson;
import java.util.Arrays;
import org.junit.Test;

/** Watchlist and alerts merge by newest change, and a removal travels as a marker. */
public class ListMergeTest
{
	private static Watchlist.Entry w(int id, long updated, boolean deleted)
	{
		Watchlist.Entry e = new Watchlist.Entry();
		e.id = id;
		e.name = "item" + id;
		e.updated = updated;
		e.deleted = deleted;
		return e;
	}

	private static AlertBook.Alert a(int id, long value, long updated, boolean deleted)
	{
		AlertBook.Alert x = new AlertBook.Alert();
		x.id = id;
		x.value = value;
		x.updated = updated;
		x.deleted = deleted;
		return x;
	}

	@Test
	public void watchlistTakesNewItemsAndNewerChangesOnly()
	{
		Watchlist list = new Watchlist(new Gson());
		list.start(null);
		list.add(1, "whip", 10, 12);
		long mine = list.everything().get(0).updated;
		assertTrue(list.merge(Arrays.asList(w(2, 5, false))));
		assertFalse(list.merge(Arrays.asList(w(1, mine - 100, true))));      // older removal is ignored
		assertTrue(list.contains(1));
		assertTrue(list.merge(Arrays.asList(w(1, mine + 100, true))));       // newer removal wins
		assertFalse(list.contains(1));
		assertEquals(1, list.snapshot().size());
	}

	@Test
	public void removedWatchItemCanBeAddedAgain()
	{
		Watchlist list = new Watchlist(new Gson());
		list.start(null);
		list.add(1, "whip", 10, 12);
		list.remove(1);
		assertFalse(list.contains(1));
		assertEquals(1, list.everything().size());                            // the removal marker is kept
		list.add(1, "whip", 11, 13);
		assertTrue(list.contains(1));
		assertEquals(1, list.everything().size());
	}

	@Test
	public void alertsMergeAndRemovedOnesNeverFire()
	{
		AlertBook book = new AlertBook(new Gson());
		book.start(null);
		book.set(5, "x", AlertBook.BUY_BELOW, 100);
		long mine = book.everything().get(0).updated;
		assertFalse(book.merge(Arrays.asList(a(5, 999, mine - 50, false))));
		assertEquals(100, book.forItem(5).value);
		assertTrue(book.merge(Arrays.asList(a(5, 777, mine + 50, false))));
		assertEquals(777, book.forItem(5).value);
		assertTrue(book.merge(Arrays.asList(a(5, 777, mine + 99, true))));
		assertEquals(null, book.forItem(5));
		assertEquals(0, book.snapshot().size());
		assertEquals(0, book.due(new java.util.HashMap<>()).size());
	}
}
