package com.ryurex.flipper.ui;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import com.google.gson.reflect.TypeToken;
import com.ryurex.flipper.tracking.StateStore;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.inject.Inject;
import javax.inject.Singleton;
import lombok.extern.slf4j.Slf4j;

/** Remembers what you set in the panel (filters, sorts, per-menu minimums) between restarts. Saved in the plugin folder. */
@Slf4j
@Singleton
public class UiState
{
	private static final String FILE = "panel.json";

	private final Gson gson;
	private final Map<String, Map<String, String>> state = new HashMap<>();
	private final List<Runnable> waiting = new ArrayList<>();
	private StateStore store;
	private boolean ready;

	@Inject
	public UiState(Gson gson)
	{
		this.gson = gson;
	}

	public void start(StateStore newStore)
	{
		List<Runnable> run;
		synchronized (this)
		{
			store = newStore;
			state.clear();
			if (newStore != null)
			{
				try
				{
					String json = newStore.read(FILE);
					Map<String, Map<String, String>> saved = json == null ? null
						: gson.fromJson(json, new TypeToken<Map<String, Map<String, String>>>() {}.getType());
					if (saved != null)
					{
						state.putAll(saved);
					}
				}
				catch (IOException | JsonSyntaxException e)
				{
					log.warn("Ryurex could not read panel settings: {}", e.getClass().getSimpleName());
				}
			}
			ready = true;
			run = new ArrayList<>(waiting);
			waiting.clear();
		}
		for (Runnable r : run)
		{
			Edt.run(r);
		}
	}

	/** Runs {@code r} on the EDT once saved settings are loaded (now, if they already are). */
	public void whenReady(Runnable r)
	{
		boolean now;
		synchronized (this)
		{
			now = ready;
			if (!now)
			{
				waiting.add(r);
			}
		}
		if (now)
		{
			Edt.run(r);
		}
	}

	public synchronized Map<String, String> get(String section)
	{
		return new HashMap<>(state.getOrDefault(section, new HashMap<>()));
	}

	public synchronized void put(String section, Map<String, String> values)
	{
		state.put(section, new HashMap<>(values));
		if (store == null)
		{
			return;
		}
		try
		{
			store.write(FILE, gson.toJson(state));
		}
		catch (IOException e)
		{
			log.warn("Ryurex could not save panel settings: {}", e.getClass().getSimpleName());
		}
	}
}
