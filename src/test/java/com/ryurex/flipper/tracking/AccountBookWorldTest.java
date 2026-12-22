package com.ryurex.flipper.tracking;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.google.gson.Gson;
import com.ryurex.flipper.api.WorldContext;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.After;
import org.junit.Test;

public class AccountBookWorldTest
{
	@After
	public void reset()
	{
		WorldContext.setHardcore(false);
	}

	@Test
	public void currentFollowsTheMode()
	{
		AccountBook book = new AccountBook(new Gson());
		book.loggedIn("rlabc", "Zezima");
		assertEquals("rlabc", book.current());
		WorldContext.setHardcore(true);
		assertEquals("rlabc__hc", book.current());
		WorldContext.setHardcore(false);
		assertEquals("rlabc", book.current());
	}

	@Test
	public void loggedOutStaysEmptyInHardcore()
	{
		AccountBook book = new AccountBook(new Gson());
		WorldContext.setHardcore(true);
		assertEquals("", book.current());
	}

	@Test
	public void hardcoreAccountGetsAReadableLabelAndModeChangesRefreshScreens()
	{
		AccountBook book = new AccountBook(new Gson());
		book.loggedIn("rlabc", "Zezima");
		book.seen("rlabc__hc");
		assertEquals("Zezima (HCW)", book.label("rlabc__hc"));
		AtomicInteger refreshed = new AtomicInteger();
		book.addListener(refreshed::incrementAndGet);
		book.refresh();
		assertTrue(refreshed.get() == 1);
	}
}
