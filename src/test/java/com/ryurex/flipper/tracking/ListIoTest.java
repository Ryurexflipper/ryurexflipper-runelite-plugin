package com.ryurex.flipper.tracking;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class ListIoTest
{
	@Test
	public void csvRoundTripKeepsCommasAndQuotes()
	{
		List<ListIo.Item> in = new ArrayList<>();
		in.add(new ListIo.Item(4151, "Abyssal whip"));
		in.add(new ListIo.Item(1, "Odd, \"name\""));
		List<ListIo.Item> back = ListIo.parse(ListIo.toCsv(in));
		assertEquals(2, back.size());
		assertEquals(1, back.get(1).id);
		assertEquals("Odd, \"name\"", back.get(1).name);
	}

	@Test
	public void jsonShapesAreAccepted()
	{
		assertEquals(1, ListIo.parse("[{\"id\":4151,\"name\":\"Abyssal whip\"}]").size());
		assertEquals(4151, ListIo.parse("{\"blocklist\":[{\"item_id\":4151,\"name\":\"x\"}]}").get(0).id);
		assertEquals("Rune scimitar", ListIo.parse("{\"favorites\":[\"Rune scimitar\"]}").get(0).name);
		assertEquals(1, ListIo.parse(ListIo.toJson(ListIo.parse("item_id,name\n1,a\n"))).size());
	}

	@Test
	public void csvWithBomCrlfAndBlankLines()
	{
		List<ListIo.Item> r = ListIo.parse("﻿item_id,name\r\n2,Cannonball\r\n\r\n3,Fire rune\r\n");
		assertEquals(2, r.size());
		assertEquals(3, r.get(1).id);
	}

	@Test
	public void garbageGivesEmpty()
	{
		assertTrue(ListIo.parse("{not json").isEmpty());
		assertTrue(ListIo.parse(null).isEmpty());
	}
}
