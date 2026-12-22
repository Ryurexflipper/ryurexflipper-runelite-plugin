package com.ryurex.flipper.tracking;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.List;
import javax.inject.Inject;
import javax.inject.Singleton;
import lombok.extern.slf4j.Slf4j;

/**
 * The RuneScape accounts this client has traded on, kept only in the plugin folder. An account is the anonymous id
 * used for syncing; its display name (read from the logged-in character) never leaves your computer.
 */
@Slf4j
@Singleton
public class AccountBook
{
	private static final String FILE = "accounts.json";

	private final Gson gson;
	private final Map<String, String> names = new LinkedHashMap<>();
	private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
	private volatile String current = "";
	private StateStore store;

	@Inject
	public AccountBook(Gson gson)
	{
		this.gson = gson;
	}

	public void addListener(Runnable l)
	{
		listeners.add(l);
	}

	@SuppressWarnings("unchecked")
	public synchronized void start(StateStore newStore)
	{
		store = newStore;
		names.clear();
		if (newStore == null)
		{
			return;
		}
		try
		{
			String json = newStore.read(FILE);
			Map<String, String> saved = json == null ? null : gson.fromJson(json, Map.class);
			if (saved != null)
			{
				names.putAll(saved);
			}
		}
		catch (IOException | JsonSyntaxException e)
		{
			log.warn("Ryurex could not read accounts: {}", e.getClass().getSimpleName());
		}
	}

	/**
	 * The account that is logged in now, or "" when nobody is. On a Hardcore World this is the character's separate
	 * Hardcore account ("<id>__hc"), so limits, flips and sessions shown follow the mode.
	 */
	public String current()
	{
		return com.ryurex.flipper.api.WorldContext.scopedAccount(current);
	}

	/** The logged-in character's main-game account id, whatever mode is active ("" when nobody is logged in). */
	public String currentBase()
	{
		return current;
	}

	/** The mode changed (main game / Hardcore): tell the screens to re-read what they show for the current account. */
	public void refresh()
	{
		fire();
	}

	/** Called when a character logs in. {@code name} may be empty if it is not known yet. */
	public void loggedIn(String id, String name)
	{
		boolean changed;
		synchronized (this)
		{
			changed = !id.equals(current);
			current = id;
			String label = name == null ? "" : name.trim();
			String old = names.get(id);
			if (old == null || (!label.isEmpty() && !label.equals(old)))
			{
				names.put(id, label.isEmpty() ? "Account " + (names.size() + 1) : label);
				changed = true;
				save();
			}
		}
		if (changed)
		{
			fire();
		}
	}

	public void loggedOut()
	{
		current = "";
		fire();
	}

	/** Make sure an id seen in fills has a label (for the simulator or accounts seen elsewhere). */
	public void seen(String id)
	{
		boolean added;
		synchronized (this)
		{
			added = !names.containsKey(id);
			if (added && id.endsWith(com.ryurex.flipper.api.WorldContext.HC_SUFFIX))
			{
				// a character's Hardcore account is the same character in the other economy
				String base = id.substring(0, id.length() - com.ryurex.flipper.api.WorldContext.HC_SUFFIX.length());
				String baseName = names.get(base);
				names.put(id, (baseName == null || baseName.isEmpty() ? "Account" : baseName) + " (HCW)");
				save();
			}
			else if (added)
			{
				names.put(id, "dev-sim".equals(id) ? "Simulator" : "Account " + (names.size() + 1));
				save();
			}
		}
		if (added)
		{
			fire();
		}
	}

	public synchronized String label(String id)
	{
		String n = names.get(id);
		if ((n == null || n.isEmpty()) && id != null && id.endsWith(com.ryurex.flipper.api.WorldContext.HC_SUFFIX))
		{
			// a Hardcore account that has no trades yet: same character, other economy
			String base = names.get(id.substring(0, id.length() - com.ryurex.flipper.api.WorldContext.HC_SUFFIX.length()));
			return (base == null || base.isEmpty() ? "Account" : base) + " (HCW)";
		}
		return n == null || n.isEmpty() ? id : n;
	}

	public synchronized Map<String, String> all()
	{
		return new LinkedHashMap<>(names);
	}

	private void fire()
	{
		for (Runnable l : listeners)
		{
			l.run();
		}
	}

	private void save()
	{
		if (store == null)
		{
			return;
		}
		try
		{
			store.write(FILE, gson.toJson(names));
		}
		catch (IOException e)
		{
			log.warn("Ryurex could not save accounts: {}", e.getClass().getSimpleName());
		}
	}
}
