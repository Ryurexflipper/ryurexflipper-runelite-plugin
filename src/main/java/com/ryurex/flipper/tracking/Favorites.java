package com.ryurex.flipper.tracking;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import com.ryurex.flipper.RyurexFlipperConfig;
import com.ryurex.flipper.api.ApiResult;
import com.ryurex.flipper.api.ProfilePage;
import com.ryurex.flipper.api.RyurexApiClient;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ScheduledExecutorService;
import java.util.function.Consumer;
import javax.inject.Inject;
import javax.inject.Singleton;
import lombok.extern.slf4j.Slf4j;

/**
 * Your starred items: the one favourites list of the plugin (Item tab star, Lists tab, Flips "Favourites only")
 * and the same list as the website's and desktop app's favourites. Kept in the plugin folder, and kept equal to the
 * account by a three-way merge against the last synced list ({@link ThreeWayMerge}), so removals on either side
 * stick instead of coming back.
 */
@Slf4j
@Singleton
public class Favorites
{
	private static final String FILE = "favorites.json";
	private static final String BASE_FILE = "favorites-base.json";

	private final RyurexApiClient api;
	private final Gson gson;
	/** Lowercase trimmed name to display name. Guarded by this. */
	private final Map<String, String> shown = new LinkedHashMap<>();
	/** Lowercase names both sides agreed on at the last sync, or null before the first. Guarded by this. */
	private Set<String> base;
	private volatile StateStore store;
	private final ChunkedSync<String> chunks;
	private final java.util.List<Runnable> listeners = new java.util.concurrent.CopyOnWriteArrayList<>();
	/** Optional item-name lookup (name to item id, 0 when unknown), set by the plugin. */
	private volatile java.util.function.Function<String, Integer> resolver;

	@Inject
	public Favorites(RyurexApiClient api, Gson gson, RyurexFlipperConfig config, ScheduledExecutorService executor)
	{
		this.api = api;
		this.gson = gson;
		this.chunks = new ChunkedSync<>(executor, config::syncChunkSize, config::syncChunkIntervalSec);
	}

	/** Loads the saved list and base. Null store: memory only. */
	public synchronized void start(StateStore newStore)
	{
		store = newStore;
		shown.clear();
		base = null;
		if (newStore == null)
		{
			return;
		}
		try
		{
			String json = newStore.read(FILE);
			String[] saved = json == null || json.trim().isEmpty() ? null : gson.fromJson(json, String[].class);
			if (saved != null)
			{
				for (String n : saved)
				{
					if (!key(n).isEmpty())
					{
						shown.put(key(n), n.trim());
					}
				}
			}
			String b = newStore.read(BASE_FILE);
			String[] keys = b == null || b.trim().isEmpty() ? null : gson.fromJson(b, String[].class);
			if (keys != null)
			{
				base = new LinkedHashSet<>();
				for (String k : keys)
				{
					base.add(key(k));
				}
			}
		}
		catch (IOException | JsonSyntaxException e)
		{
			log.warn("Ryurex could not read favourites: {}", e.getClass().getSimpleName());
		}
	}

	/** Called (any thread) whenever the list changes, e.g. so the Flips tab can reload "Favourites only". */
	public void addListener(Runnable r)
	{
		listeners.add(r);
	}

	private void fire()
	{
		for (Runnable r : listeners)
		{
			try
			{
				r.run();
			}
			catch (RuntimeException e)
			{
				log.debug("favourites listener failed", e);
			}
		}
	}

	public void setResolver(java.util.function.Function<String, Integer> byName)
	{
		this.resolver = byName;
	}

	private static String key(String name)
	{
		return name == null ? "" : name.trim().toLowerCase(Locale.ROOT);
	}

	public synchronized boolean contains(String name)
	{
		return shown.containsKey(key(name));
	}

	/**
	 * Item ids of the starred names that the item lookup knows, for filtering the Flips list here (so it shows this
	 * list even before a sync). At most {@code max}.
	 */
	public java.util.List<Integer> ids(int max)
	{
		java.util.function.Function<String, Integer> lookup = resolver;
		java.util.List<Integer> out = new java.util.ArrayList<>();
		if (lookup == null)
		{
			return out;
		}
		for (String n : sortedNames())
		{
			if (out.size() >= max)
			{
				break;
			}
			try
			{
				Integer id = lookup.apply(n);
				if (id != null && id > 0)
				{
					out.add(id);
				}
			}
			catch (RuntimeException e)
			{
				// unknown name, skip
			}
		}
		return out;
	}

	/** Merges with the account's list (same as a sync, without a summary). Any thread. */
	public void refresh(Runnable done)
	{
		sync(null, x ->
		{
			if (done != null)
			{
				done.run();
			}
		});
	}

	/**
	 * Stars or unstars an item. The change is kept here at once and sent to the account; if that fails the next sync
	 * sends it again. {@code done} gets the new state (any thread).
	 */
	public void set(String name, boolean starred, Consumer<Boolean> done)
	{
		String k = key(name);
		if (k.isEmpty())
		{
			done.accept(false);
			return;
		}
		synchronized (this)
		{
			if (starred)
			{
				shown.put(k, name.trim());
			}
			else
			{
				shown.remove(k);
			}
			save();
		}
		fire();
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("action", starred ? "add" : "remove");
		body.put("name", name.trim());
		api.post("api/v1/plugin/favorite", body, Object.class, r ->
		{
			if (r.isOk())
			{
				confirmed(java.util.Collections.singletonList(name), starred);
			}
			done.accept(contains(name));
		});
	}

	private synchronized void confirmed(java.util.Collection<String> batch, boolean added)
	{
		if (base == null)
		{
			return;
		}
		for (String n : batch)
		{
			if (added)
			{
				base.add(key(n));
			}
			else
			{
				base.remove(key(n));
			}
		}
		saveBase();
	}

	/** Starred item names, sorted, as shown to the user. */
	public synchronized java.util.List<String> sortedNames()
	{
		java.util.List<String> out = new java.util.ArrayList<>(shown.values());
		out.sort(String.CASE_INSENSITIVE_ORDER);
		return out;
	}

	public synchronized int size()
	{
		return shown.size();
	}

	/** Stars imported names here, skipping ones already starred. The next sync (started now) sends them in chunks. */
	public ListIo.Merge addAll(java.util.List<ListIo.Item> rows)
	{
		ListIo.Merge m = new ListIo.Merge();
		synchronized (this)
		{
			for (ListIo.Item r : rows)
			{
				String k = key(r.name);
				if (k.isEmpty() || shown.containsKey(k))
				{
					m.skipped++;
					continue;
				}
				shown.put(k, r.name.trim());
				m.added++;
			}
			if (m.added > 0)
			{
				save();
			}
		}
		if (m.added > 0)
		{
			fire();
			sync(null, x ->
			{
			});
		}
		return m;
	}

	/** Removes every star here. The sync that starts now sends the removals in chunks. */
	public void clear()
	{
		synchronized (this)
		{
			shown.clear();
			save();
		}
		fire();
		sync(null, x ->
		{
		});
	}

	/** Latest sync progress such as "Favorites syncing 40/300", or "" when no sync runs. */
	public String syncStatus()
	{
		return chunks.status();
	}

	/** Same as {@link #sync(Consumer, Consumer)} without a progress listener. */
	public void sync(Consumer<String> done)
	{
		sync(null, done);
	}

	/**
	 * Two-way sync with the account: fetches the profile once, three-way merges with the last synced list (names
	 * matched trimmed and case-insensitively), then sends the adds and removes in chunks. One sync at a time.
	 * Names the item resolver cannot find are kept but listed in the summary.
	 */
	public void sync(Consumer<String> progress, Consumer<String> done)
	{
		if (!chunks.tryClaim())
		{
			done.accept("Favorites is already syncing (" + chunks.status() + ")");
			return;
		}
		try
		{
			api.get("api/v1/plugin/profile", ProfilePage.class, r -> onProfile(r, progress, done));
		}
		catch (RuntimeException e)
		{
			chunks.release();
			done.accept("favorites not synced");
		}
	}

	private void onProfile(com.ryurex.flipper.api.ApiResult<ProfilePage> r, Consumer<String> progress, Consumer<String> done)
	{
		if (!r.isOk() || r.getValue() == null || r.getValue().getFavorites() == null)
		{
			chunks.release();
			done.accept(r.getStatus() == com.ryurex.flipper.api.ApiResult.Status.RATE_LIMITED
				? "favorites not synced (rate limited, try again shortly)" : "favorites not synced");
			return;
		}
		Map<String, String> remote = new java.util.LinkedHashMap<>();
		for (String n : r.getValue().getFavorites())
		{
			if (!key(n).isEmpty())
			{
				remote.putIfAbsent(key(n), n.trim());
			}
		}
		int pulled;
		int dropped;
		java.util.List<String> unresolved = new java.util.ArrayList<>();
		java.util.List<String> adds = new java.util.ArrayList<>();
		java.util.List<String> removes = new java.util.ArrayList<>();
		java.util.function.Function<String, Integer> lookup = resolver;
		synchronized (this)
		{
			ThreeWayMerge.Result<String, String> m = ThreeWayMerge.merge(new LinkedHashMap<>(shown), remote, base);
			shown.clear();
			shown.putAll(m.merged);
			adds.addAll(m.toAdd.values());
			removes.addAll(m.toRemove.values());
			base = m.base;
			pulled = m.pulled.size();
			dropped = m.dropped.size();
			save();
			saveBase();
			if (lookup != null)
			{
				for (String n : shown.values())
				{
					if (!resolves(lookup, n))
					{
						unresolved.add(n);
					}
				}
			}
		}
		if (pulled > 0 || dropped > 0)
		{
			fire();
		}
		final int pulledCount = pulled;
		final int droppedCount = dropped;
		final int total = size();
		if (progress != null && pulled > 0)
		{
			progress.accept("Favorites pulled " + pulled + " from account");
		}
		chunks.run("Favorites", adds, removes, this::postMany, progress, sent ->
		{
			String note = unresolved.isEmpty() ? "" : ", " + unresolved.size() + " not found in item list: "
				+ String.join(", ", unresolved.subList(0, Math.min(5, unresolved.size())))
				+ (unresolved.size() > 5 ? "..." : "");
			done.accept("favorites " + total + " (" + pulledCount + " from account, "
				+ (droppedCount > 0 ? droppedCount + " removed on account, " : "") + sent + note + ")");
		});
	}

	private static boolean resolves(java.util.function.Function<String, Integer> lookup, String name)
	{
		try
		{
			Integer id = lookup.apply(name.trim());
			return id != null && id > 0;
		}
		catch (RuntimeException e)
		{
			return true; // cannot check, so do not complain
		}
	}

	private void postMany(String action, java.util.List<String> batch, Consumer<ApiResult<Object>> callback)
	{
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("action", action);
		body.put("names", batch);
		api.post("api/v1/plugin/favorite", body, Object.class, r ->
		{
			if (r.isOk())
			{
				confirmed(batch, "add_many".equals(action));
			}
			callback.accept(r);
		});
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
			s.write(FILE, gson.toJson(shown.values().toArray(new String[0])));
		}
		catch (IOException e)
		{
			log.warn("Ryurex could not save favourites: {}", e.getClass().getSimpleName());
		}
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
			s.write(BASE_FILE, gson.toJson(base.toArray(new String[0])));
		}
		catch (IOException e)
		{
			log.warn("Ryurex could not save favourites: {}", e.getClass().getSimpleName());
		}
	}
}
