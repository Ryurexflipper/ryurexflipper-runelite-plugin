package com.ryurex.flipper.tracking;

import com.google.gson.Gson;
import com.ryurex.flipper.RyurexFlipperConfig;
import com.ryurex.flipper.api.RyurexApiClient;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import okhttp3.OkHttpClient;
import org.junit.Test;
import static org.junit.Assert.*;

public class BlockListTest
{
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

	/** No key set, so the upload is skipped and nothing touches the network. */
	private static BlockList newList()
	{
		RyurexFlipperConfig cfg = new RyurexFlipperConfig()
		{
		};
		return new BlockList(new RyurexApiClient(new OkHttpClient(), new Gson(), cfg), new Gson(), cfg, null);
	}

	@Test
	public void blockUnblockAndPersist()
	{
		MemoryStore store = new MemoryStore();
		BlockList a = newList();
		a.start(store);
		a.block(4151, "Abyssal whip");
		a.block(1511, "Logs");
		a.block(4151, "Abyssal whip");
		assertEquals(2, a.size());
		assertTrue(a.contains(4151));
		assertEquals("4151,1511", a.idsCsv());

		BlockList b = newList();
		b.start(store);
		assertEquals(2, b.size());
		b.unblock(4151);
		assertFalse(b.contains(4151));

		BlockList c = newList();
		c.start(store);
		assertEquals("1511", c.idsCsv());
		assertEquals("Logs", c.snapshot().get(1511));
	}

	@Test
	public void badIdsAndMissingStoreAreHarmless()
	{
		BlockList a = newList();
		a.start(null);
		a.block(0, "x");
		a.block(-3, "y");
		a.block(5, null);
		assertEquals(1, a.size());
		assertEquals("", newList().idsCsv());
	}

	@Test
	public void importMergesAndSkipsDuplicates()
	{
		BlockList a = newList();
		a.start(new MemoryStore());
		a.block(1, "Cannonball");
		ListIo.Merge m = a.addAll(ListIo.parse("item_id,name\n1,Cannonball\n2,Fire rune\n2,Fire rune\n,Cannonball\n,Unknown thing\n"));
		assertEquals(1, m.added);
		assertEquals(4, m.skipped);
		assertEquals(2, a.size());
		ListIo.Merge again = a.addAll(ListIo.parse("item_id,name\n1,Cannonball\n2,Fire rune\n"));
		assertEquals(0, again.added);
		a.clear();
		assertEquals(0, a.size());
	}
}
