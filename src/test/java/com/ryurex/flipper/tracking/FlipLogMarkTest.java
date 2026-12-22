package com.ryurex.flipper.tracking;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.google.gson.Gson;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import org.junit.Test;

public class FlipLogMarkTest
{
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
	public void hasFlipNearMatchesItemAccountAndTenMinutes()
	{
		FlipLog log = new FlipLog(new Gson());
		log.start(new Mem());
		log.recordManual("rlA", 7, 3, 100, 130, 80, 10_000);
		assertTrue(log.hasFlipNear("rlA", 7, 10_000));
		assertTrue(log.hasFlipNear("rlA", 7, 10_599));
		assertFalse(log.hasFlipNear("rlA", 7, 10_600));
		assertFalse(log.hasFlipNear("rlA", 8, 10_000));
		assertFalse(log.hasFlipNear("rlB", 7, 10_000));
	}
}
