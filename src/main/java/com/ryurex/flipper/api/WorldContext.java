package com.ryurex.flipper.api;

import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Which Grand Exchange economy the player is in right now: the main game or a Hardcore World (separate economy).
 *
 * A plain static holder on purpose: the API client and the sync classes only need to read one flag, and tests build
 * them without any injection. Written from the client thread on login and world hop, read from any thread.
 */
public final class WorldContext
{
	/** Suffix that keeps a character's Hardcore trades apart from its main-game trades (same one the server uses). */
	public static final String HC_SUFFIX = "__hc";

	private static volatile boolean hardcore;
	private static final CopyOnWriteArrayList<Runnable> LISTENERS = new CopyOnWriteArrayList<>();

	private WorldContext()
	{
	}

	public static boolean isHardcore()
	{
		return hardcore;
	}

	public static void setHardcore(boolean value)
	{
		boolean changed = hardcore != value;
		hardcore = value;
		if (changed)
		{
			for (Runnable l : LISTENERS)
			{
				l.run();
			}
		}
	}

	/** Called (on whatever thread changed the world) when the economy switches, so the UI can reload. */
	public static void addListener(Runnable l)
	{
		LISTENERS.add(l);
	}

	public static void removeListener(Runnable l)
	{
		LISTENERS.remove(l);
	}

	/** "hc" on a Hardcore World, otherwise "main". */
	public static String world()
	{
		return hardcore ? "hc" : "main";
	}

	/** The account id to use for local state and uploads: Hardcore gets its own, so nothing mixes with main. */
	public static String scopedAccount(String account)
	{
		if (hardcore && account != null && !account.isEmpty() && !account.endsWith(HC_SUFFIX))
		{
			return account + HC_SUFFIX;
		}
		return account;
	}

	/** The world a stored account id belongs to. */
	public static String worldOf(String account)
	{
		return account != null && account.endsWith(HC_SUFFIX) ? "hc" : "main";
	}

	/** Routes whose answers differ per economy (the server accepts ?world= on these). */
	static final Set<String> WORLD_ROUTES = Set.of("plugin/market", "plugin/picks", "plugin/scan", "plugin/item");

	/** True when this request asked the server for Hardcore prices. */
	static boolean wantsHardcore(okhttp3.HttpUrl url)
	{
		return "hc".equals(url.queryParameter("world"));
	}

	private static final java.util.regex.Pattern HC_ANSWER = java.util.regex.Pattern.compile("\"world\"\\s*:\\s*\"hc\"");

	/** True when the server's JSON answer says it is for the Hardcore economy ("world":"hc"). */
	static boolean answeredHardcore(String json)
	{
		return json != null && HC_ANSWER.matcher(json).find();
	}

	static boolean isWorldRoute(String path)
	{
		String p = path == null ? "" : path;
		for (String r : WORLD_ROUTES)
		{
			if (p.endsWith(r))
			{
				return true;
			}
		}
		return false;
	}
}
