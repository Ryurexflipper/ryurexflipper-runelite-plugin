package com.ryurex.flipper.tracking;

import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.junit.Test;
import static org.junit.Assert.*;

public class ThreeWayMergeTest
{
	private static Map<Integer, String> m(Integer... ids)
	{
		Map<Integer, String> out = new LinkedHashMap<>();
		for (Integer id : ids)
		{
			out.put(id, "item" + id);
		}
		return out;
	}

	private static Set<Integer> s(Integer... ids)
	{
		return new HashSet<>(Arrays.asList(ids));
	}

	@Test
	public void remoteOnlyInBaseIsRemovedLocallySoSendRemove()
	{
		ThreeWayMerge.Result<Integer, String> r = ThreeWayMerge.merge(m(), m(1), s(1));
		assertEquals(s(1), r.toRemove.keySet());
		assertTrue(r.merged.isEmpty());
		assertTrue(r.toAdd.isEmpty());
	}

	@Test
	public void remoteOnlyNotInBaseIsPulled()
	{
		ThreeWayMerge.Result<Integer, String> r = ThreeWayMerge.merge(m(), m(1), s());
		assertEquals(s(1), r.merged.keySet());
		assertEquals(Arrays.asList(1), r.pulled);
		assertTrue(r.toRemove.isEmpty());
	}

	@Test
	public void localOnlyInBaseWasRemovedRemotelySoDropIt()
	{
		ThreeWayMerge.Result<Integer, String> r = ThreeWayMerge.merge(m(1, 2), m(), s(1, 2));
		assertTrue(r.merged.isEmpty());
		assertTrue(r.toAdd.isEmpty());
		assertEquals(Arrays.asList(1, 2), r.dropped);
		assertTrue(r.base.isEmpty());
	}

	@Test
	public void localOnlyNotInBaseIsSentAsAdd()
	{
		ThreeWayMerge.Result<Integer, String> r = ThreeWayMerge.merge(m(1), m(), s());
		assertEquals(s(1), r.merged.keySet());
		assertEquals(s(1), r.toAdd.keySet());
	}

	@Test
	public void bothSidesKeep()
	{
		ThreeWayMerge.Result<Integer, String> r = ThreeWayMerge.merge(m(1), m(1), s(1));
		assertEquals(s(1), r.merged.keySet());
		assertTrue(r.toAdd.isEmpty());
		assertTrue(r.toRemove.isEmpty());
		assertEquals(s(1), r.base);
	}

	@Test
	public void firstSyncWithoutBaseIsUnion()
	{
		ThreeWayMerge.Result<Integer, String> r = ThreeWayMerge.merge(m(1, 2), m(2, 3), null);
		assertEquals(s(1, 2, 3), r.merged.keySet());
		assertEquals(s(1), r.toAdd.keySet());
		assertTrue(r.toRemove.isEmpty());
		assertTrue(r.dropped.isEmpty());
		assertEquals(s(2, 3), r.base);
	}

	@Test
	public void mixedChanges()
	{
		ThreeWayMerge.Result<Integer, String> r = ThreeWayMerge.merge(m(2, 3, 4), m(1, 3, 5), s(1, 2, 3));
		assertEquals(s(3, 4, 5), r.merged.keySet());
		assertEquals(s(4), r.toAdd.keySet());
		assertEquals(s(1), r.toRemove.keySet());
		assertEquals(Arrays.asList(2), r.dropped);
		assertEquals(Arrays.asList(5), r.pulled);
	}
}
