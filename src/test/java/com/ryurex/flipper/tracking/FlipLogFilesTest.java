package com.ryurex.flipper.tracking;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.google.gson.Gson;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import org.junit.Test;

public class FlipLogFilesTest
{
	/** In-memory stand-in for the plugin's data folder. */
	private static final class Mem implements StateStore
	{
		final Map<String, String> files = new HashMap<>();

		@Override
		public String read(String name) throws IOException
		{
			return files.get(name);
		}

		@Override
		public void write(String name, String json) throws IOException
		{
			files.put(name, json);
		}
	}

	@Test
	public void eachAccountGetsItsOwnFileAndReloadsIntact()
	{
		Mem mem = new Mem();
		FlipLog log = new FlipLog(new Gson());
		log.start(mem);
		log.record("rlA", 1, 10, 100, 120, 150, 1000);
		log.record("rlB", 2, 5, 200, 260, 250, 2000);
		log.flush();
		assertTrue(mem.files.containsKey("flips-rlA.json"));
		assertTrue(mem.files.containsKey("flips-rlB.json"));
		assertTrue(mem.files.get("flips-accounts.json").contains("rlA"));

		FlipLog again = new FlipLog(new Gson());
		again.start(mem);
		assertEquals(1, again.size("rlA"));
		assertEquals(1, again.size("rlB"));
		assertEquals(2, again.recent(10, null).get(0).itemId);   // newest first
	}

	@Test
	public void oldSharedFileIsMigratedOnceAndThenEmptied()
	{
		Mem mem = new Mem();
		mem.files.put("flips.json", "[{\"account\":\"rlA\",\"itemId\":7,\"qty\":1,\"buy\":10,\"sell\":20,\"profit\":9,\"ts\":500},"
			+ "{\"account\":\"rlB\",\"itemId\":8,\"qty\":2,\"buy\":10,\"sell\":20,\"profit\":18,\"ts\":600}]");
		FlipLog log = new FlipLog(new Gson());
		log.start(mem);
		assertEquals(2, log.recent(10, null).size());
		log.flush();
		assertEquals("[]", mem.files.get("flips.json"));
		assertTrue(mem.files.containsKey("flips-rlA.json"));

		FlipLog again = new FlipLog(new Gson());
		again.start(mem);
		assertEquals(2, again.recent(10, null).size());   // no duplicates after the migration
	}

	@Test
	public void oneBusyAccountDoesNotPushOutAnother()
	{
		Mem mem = new Mem();
		FlipLog log = new FlipLog(new Gson());
		log.start(mem);
		log.record("rlQuiet", 1, 1, 10, 20, 9, 1);
		for (int i = 0; i < 1100; i++)
		{
			log.record("rlBusy", 100 + i, 1, 10, 20, 9, 10 + i);
		}
		assertEquals(1, log.size("rlQuiet"));
		assertEquals(1000, log.size("rlBusy"));
	}

	@Test
	public void accountNamesCannotEscapeTheFolder()
	{
		assertEquals("flips-.._x.json".replace("..", "__"), FlipLog.fileFor("../x"));
		assertEquals("flips-dev.json", FlipLog.fileFor(""));
	}
}
