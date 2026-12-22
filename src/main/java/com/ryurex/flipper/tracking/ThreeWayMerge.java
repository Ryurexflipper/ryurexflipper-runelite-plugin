package com.ryurex.flipper.tracking;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Merges a list kept here with the account's copy, using the last list both sides agreed on (the base) to tell an
 * add from a removal:
 * <ul>
 * <li>only on the account, in base: removed here, so send a remove</li>
 * <li>only on the account, not in base: added elsewhere, so take it</li>
 * <li>only here, in base: removed elsewhere, so drop it here</li>
 * <li>only here, not in base: added here, so send an add</li>
 * <li>on both: keep</li>
 * </ul>
 * With no base yet (first sync) nothing is treated as removed: the result is the union of both sides.
 * Pure: no IO, no threads.
 */
public final class ThreeWayMerge
{
	private ThreeWayMerge()
	{
	}

	public static final class Result<K, V>
	{
		/** The new list for this side. */
		public final Map<K, V> merged = new LinkedHashMap<>();
		/** To send as adds. */
		public final Map<K, V> toAdd = new LinkedHashMap<>();
		/** To send as removes (values are the account's). */
		public final Map<K, V> toRemove = new LinkedHashMap<>();
		/** Taken from the account. */
		public final List<K> pulled = new ArrayList<>();
		/** Dropped here because they were removed elsewhere. */
		public final List<K> dropped = new ArrayList<>();
		/**
		 * The base to save now: everything the account has at this moment. Confirmed adds are put in and confirmed
		 * removes taken out as the sends succeed, so a failed send is retried by the next sync.
		 */
		public final Set<K> base = new LinkedHashSet<>();
	}

	/**
	 * @param local this side's list (key to display value)
	 * @param remote the account's list
	 * @param base last agreed keys, or null when there has never been a sync
	 */
	public static <K, V> Result<K, V> merge(Map<K, V> local, Map<K, V> remote, Set<K> base)
	{
		Result<K, V> r = new Result<>();
		for (Map.Entry<K, V> e : local.entrySet())
		{
			K k = e.getKey();
			if (remote.containsKey(k))
			{
				r.merged.put(k, e.getValue());
			}
			else if (base != null && base.contains(k))
			{
				r.dropped.add(k);
			}
			else
			{
				r.merged.put(k, e.getValue());
				r.toAdd.put(k, e.getValue());
			}
		}
		for (Map.Entry<K, V> e : remote.entrySet())
		{
			K k = e.getKey();
			r.base.add(k);
			if (local.containsKey(k))
			{
				continue;
			}
			if (base != null && base.contains(k))
			{
				r.toRemove.put(k, e.getValue());
			}
			else
			{
				r.merged.put(k, e.getValue());
				r.pulled.add(k);
			}
		}
		return r;
	}
}
