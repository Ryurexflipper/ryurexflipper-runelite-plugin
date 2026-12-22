package com.ryurex.flipper.tracking;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import com.ryurex.flipper.RyurexFlipperConfig;
import com.ryurex.flipper.api.RyurexApiClient;
import java.io.IOException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ScheduledExecutorService;
import java.util.function.Consumer;
import javax.inject.Inject;
import javax.inject.Singleton;
import lombok.extern.slf4j.Slf4j;

/**
 * Items the player does not want to see in the Flips list. The list lives in the plugin's own folder, so it works
 * offline and without a key, and is also sent to the Ryurex account (chunked, see {@link ChunkedSync}) so the website can use it.
 * Blocked items stay hidden here whether or not that upload succeeded.
 */
@Slf4j
@Singleton
public class BlockList
{
	private static final String FILE = "blocklist.json";

	private final RyurexApiClient api;
	private final Gson gson;
	/** Legacy pending-removals file; read once and turned into base entries so those removals are still sent. */
	private static final String REMOVED_FILE = "blocklist-removed.json";
	/** Ids both sides agreed on at the last sync (see {@link ThreeWayMerge}); missing until the first sync. */
	private static final String BASE_FILE = "blocklist-base.json";

	private final ChunkedSync<Map.Entry<Integer, String>> chunks;
	private final Map<Integer, String> items = new LinkedHashMap<>();
	/** Last agreed ids, or null before the first sync. */
	private java.util.Set<Integer> base;
	private volatile StateStore store;

	@Inject
	public BlockList(RyurexApiClient api, Gson gson, RyurexFlipperConfig config, ScheduledExecutorService executor)
	{
		this.api = api;
		this.gson = gson;
		this.chunks = new ChunkedSync<>(executor, config::syncChunkSize, config::syncChunkIntervalSec);
	}

	public synchronized void start(StateStore newStore)
	{
		store = newStore;
		items.clear();
		base = null;
		if (newStore == null)
		{
			return;
		}
		try
		{
			String json = newStore.read(FILE);
			Entry[] saved = json == null ? null : gson.fromJson(json, Entry[].class);
			if (saved != null)
			{
				for (Entry e : saved)
				{
					if (e != null && e.id > 0)
					{
						items.put(e.id, e.name == null ? "" : e.name);
					}
				}
			}
			String b = newStore.read(BASE_FILE);
			int[] ids = b == null || b.trim().isEmpty() ? null : gson.fromJson(b, int[].class);
			if (ids != null)
			{
				base = new java.util.LinkedHashSet<>();
				for (int id : ids)
				{
					base.add(id);
				}
			}
			// migrate the old pending-removals file: an id in base that is not here is sent as a remove
			String removed = newStore.read(REMOVED_FILE);
			Entry[] gone = removed == null || removed.trim().isEmpty() ? null : gson.fromJson(removed, Entry[].class);
			if (gone != null && gone.length > 0)
			{
				if (base == null)
				{
					base = new java.util.LinkedHashSet<>();
				}
				for (Entry e : gone)
				{
					if (e != null && e.id > 0 && !items.containsKey(e.id))
					{
						base.add(e.id);
					}
				}
				saveBase();
			}
			if (removed != null && !removed.trim().isEmpty())
			{
				newStore.write(REMOVED_FILE, "");
			}
		}
		catch (IOException | JsonSyntaxException e)
		{
			log.warn("Ryurex could not read the block list: {}", e.getClass().getSimpleName());
		}
	}

	public synchronized boolean contains(int id)
	{
		return items.containsKey(id);
	}

	public synchronized int size()
	{
		return items.size();
	}

	/** Blocked ids, comma separated, for the market query. */
	public synchronized String idsCsv()
	{
		StringBuilder sb = new StringBuilder();
		for (Integer id : items.keySet())
		{
			if (sb.length() > 0)
			{
				sb.append(',');
			}
			sb.append(id);
		}
		return sb.toString();
	}

	/** Blocked items sorted by name. */
	public synchronized Map<Integer, String> snapshot()
	{
		Map<Integer, String> byName = new TreeMap<>();
		Map<String, Integer> sorted = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
		for (Map.Entry<Integer, String> e : items.entrySet())
		{
			sorted.put(e.getValue() + "\u0000" + e.getKey(), e.getKey());
		}
		Map<Integer, String> out = new LinkedHashMap<>();
		for (Integer id : sorted.values())
		{
			out.put(id, items.get(id));
		}
		return Collections.unmodifiableMap(out);
	}

	public void block(int id, String name)
	{
		change(id, name == null ? "" : name, true);
	}

	public void unblock(int id)
	{
		String name;
		synchronized (this)
		{
			name = items.getOrDefault(id, "");
		}
		change(id, name, false);
	}

	/**
	 * Adds imported rows. Duplicates (same id, or a name-only row whose name is already listed) are skipped, and a
	 * name-only row that matches nothing is skipped too since an id is needed to block. Each new item is also sent
	 * to the account (best effort).
	 */
	public ListIo.Merge addAll(java.util.List<ListIo.Item> rows)
	{
		ListIo.Merge m = new ListIo.Merge();
		Map<Integer, String> added = new LinkedHashMap<>();
		synchronized (this)
		{
			Map<String, Integer> byName = new java.util.HashMap<>();
			for (Map.Entry<Integer, String> e : items.entrySet())
			{
				byName.put(e.getValue().toLowerCase(java.util.Locale.ROOT), e.getKey());
			}
			for (ListIo.Item r : rows)
			{
				int id = r.id;
				if (id <= 0)
				{
					Integer known = byName.get(r.name.toLowerCase(java.util.Locale.ROOT));
					id = known == null ? 0 : known;
				}
				if (id <= 0 || items.containsKey(id))
				{
					m.skipped++;
					continue;
				}
				items.put(id, r.name);
				byName.put(r.name.toLowerCase(java.util.Locale.ROOT), id);
				added.put(id, r.name);
				m.added++;
			}
			if (m.added > 0)
			{
				save();
			}
		}
		if (!added.isEmpty())
		{
			// new items reach the account through the chunked sync, not one request each
			sync(null, x ->
			{
			});
		}
		return m;
	}

	/**
	 * Removes every blocked item here. The sync that starts now sends the removals (items in the last synced list
	 * that are gone here), in chunks, so a big list does not hit the rate limit.
	 */
	public void clear()
	{
		synchronized (this)
		{
			items.clear();
			save();
		}
		sync(null, s ->
		{
		});
	}

	/** Latest sync progress such as "Blocklist syncing 300/767", or "" when no sync runs. */
	public String syncStatus()
	{
		return chunks.status();
	}

	private void change(int id, String name, boolean add)
	{
		if (id <= 0)
		{
			return;
		}
		synchronized (this)
		{
			if (add)
			{
				items.put(id, name);
			}
			else
			{
				items.remove(id);
			}
			save();
		}
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("action", add ? "add" : "remove");
		body.put("id", id);
		body.put("name", name);
		// Best effort single change; if it fails, the next sync sees the difference from base and sends it again.
		api.post("api/v1/plugin/blocklist", body, Object.class, r ->
		{
			if (r.isOk())
			{
				confirmed(java.util.Collections.singletonList(id), add);
			}
		});
	}

	/** The account confirmed these adds or removes: move base to match, if there is a base yet. */
	private synchronized void confirmed(java.util.Collection<Integer> ids, boolean added)
	{
		if (base == null)
		{
			return;
		}
		if (added)
		{
			base.addAll(ids);
		}
		else
		{
			base.removeAll(ids);
		}
		saveBase();
	}

	/** Same as {@link #sync(Consumer, Consumer)} without a progress listener. */
	public void sync(Consumer<String> done)
	{
		sync(null, done);
	}

	/**
	 * Two-way sync with the account: fetches the profile once and does a three-way merge against the last synced
	 * list ({@link ThreeWayMerge}), so removals on either side stick; then sends the adds and removes in chunks (chunk size and
	 * interval come from the Sync settings). Only one sync runs at a time. {@code progress} (may be null) gets
	 * "Blocklist syncing 300/767" style text, {@code done} the final summary (any thread).
	 */
	public void sync(Consumer<String> progress, Consumer<String> done)
	{
		if (!chunks.tryClaim())
		{
			done.accept("Blocklist is already syncing (" + chunks.status() + ")");
			return;
		}
		try
		{
			api.get("api/v1/plugin/profile", com.ryurex.flipper.api.ProfilePage.class, r -> onProfile(r, progress, done));
		}
		catch (RuntimeException e)
		{
			chunks.release();
			done.accept("block list not synced");
		}
	}

	private void onProfile(com.ryurex.flipper.api.ApiResult<com.ryurex.flipper.api.ProfilePage> r, Consumer<String> progress,
		Consumer<String> done)
	{
		if (!r.isOk() || r.getValue() == null)
		{
			chunks.release();
			done.accept(r.getStatus() == com.ryurex.flipper.api.ApiResult.Status.RATE_LIMITED
				? "block list not synced (rate limited, try again shortly)" : "block list not synced");
			return;
		}
		Map<Integer, String> remote = new LinkedHashMap<>();
		if (r.getValue().getBlocklist() != null)
		{
			for (com.ryurex.flipper.api.ProfilePage.Blocked b : r.getValue().getBlocklist())
			{
				if (b != null && b.getId() > 0)
				{
					remote.put(b.getId(), b.getName() == null ? "" : b.getName());
				}
			}
		}
		int pulled;
		int dropped;
		java.util.List<Map.Entry<Integer, String>> adds = new java.util.ArrayList<>();
		java.util.List<Map.Entry<Integer, String>> removes = new java.util.ArrayList<>();
		synchronized (this)
		{
			ThreeWayMerge.Result<Integer, String> m = ThreeWayMerge.merge(items, remote, base);
			items.clear();
			items.putAll(m.merged);
			adds.addAll(m.toAdd.entrySet());
			removes.addAll(m.toRemove.entrySet());
			base = m.base;
			pulled = m.pulled.size();
			dropped = m.dropped.size();
			save();
			saveBase();
		}
		final int pulledCount = pulled;
		final int droppedCount = dropped;
		final int total = size();
		if (progress != null && pulled > 0)
		{
			progress.accept("Blocklist pulled " + pulled + " from account");
		}
		chunks.run("Blocklist", adds, removes, this::postMany, progress,
			sent -> done.accept("block list " + total + " (" + pulledCount + " from account, "
				+ (droppedCount > 0 ? droppedCount + " removed on account, " : "") + sent + ")"));
	}

	private void postMany(String action, java.util.List<Map.Entry<Integer, String>> batch,
		Consumer<com.ryurex.flipper.api.ApiResult<Object>> callback)
	{
		java.util.List<Map<String, Object>> rows = new java.util.ArrayList<>();
		for (Map.Entry<Integer, String> e : batch)
		{
			Map<String, Object> row = new LinkedHashMap<>();
			row.put("id", e.getKey());
			row.put("name", e.getValue() == null ? "" : e.getValue());
			rows.add(row);
		}
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("action", action);
		body.put("items", rows);
		api.post("api/v1/plugin/blocklist", body, Object.class, r ->
		{
			if (r.isOk())
			{
				java.util.List<Integer> ids = new java.util.ArrayList<>();
				for (Map.Entry<Integer, String> e : batch)
				{
					ids.add(e.getKey());
				}
				confirmed(ids, "add_many".equals(action));
			}
			callback.accept(r);
		});
	}

	private void saveBase()
	{
		StateStore s = store;
		if (s == null || base == null)
		{
			return;
		}
		try
		{
			int[] out = new int[base.size()];
			int i = 0;
			for (Integer id : base)
			{
				out[i++] = id;
			}
			s.write(BASE_FILE, gson.toJson(out));
		}
		catch (IOException e)
		{
			log.warn("Ryurex could not save the block list: {}", e.getClass().getSimpleName());
		}
	}

	private void save()
	{
		StateStore s = store;
		if (s == null)
		{
			return;
		}
		try
		{
			Entry[] out = new Entry[items.size()];
			int i = 0;
			for (Map.Entry<Integer, String> e : items.entrySet())
			{
				out[i++] = new Entry(e.getKey(), e.getValue());
			}
			s.write(FILE, gson.toJson(out));
		}
		catch (IOException e)
		{
			log.warn("Ryurex could not save the block list: {}", e.getClass().getSimpleName());
		}
	}

	private static final class Entry
	{
		int id;
		String name;

		Entry(int id, String name)
		{
			this.id = id;
			this.name = name;
		}
	}
}
