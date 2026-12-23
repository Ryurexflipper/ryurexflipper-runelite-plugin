package com.ryurex.flipper.tracking;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Shared import/export format for the favourites and blocklist, the same on every Ryurex surface: CSV with the
 * header {@code item_id,name} (default), or JSON. Import reads both: a CSV, a bare JSON array of {id,name} or
 * {item_id,name} objects (or plain name strings), {"blocklist":[...]} or {"favorites":[...]}.
 */
public final class ListIo
{
	private ListIo()
	{
	}

	/** One row of a list. id is 0 when the file only had a name. */
	public static final class Item
	{
		public final int id;
		public final String name;

		public Item(int id, String name)
		{
			this.id = id;
			this.name = name == null ? "" : name.trim();
		}
	}

	/** Result of a merge: how many were new and how many were skipped as duplicates (or unusable). */
	public static final class Merge
	{
		public int added;
		public int skipped;

		public String summary()
		{
			return "added " + added + ", skipped " + skipped;
		}
	}

	public static String toCsv(List<Item> items)
	{
		StringBuilder sb = new StringBuilder("item_id,name\n");
		for (Item i : items)
		{
			sb.append(i.id > 0 ? String.valueOf(i.id) : "").append(',').append(csvField(i.name)).append('\n');
		}
		return sb.toString();
	}

	public static String toJson(List<Item> items)
	{
		StringBuilder sb = new StringBuilder("[");
		for (Item i : items)
		{
			JsonObject o = new JsonObject();
			o.addProperty("id", i.id);
			o.addProperty("name", i.name);
			// JsonObject writes its own valid JSON, so no Gson instance is needed (Plugin Hub rule)
			sb.append(sb.length() > 1 ? ",\n  " : "\n  ").append(o);
		}
		return sb.append(items.isEmpty() ? "]\n" : "\n]\n").toString();
	}

	private static String csvField(String s)
	{
		if (s.indexOf(',') >= 0 || s.indexOf('"') >= 0 || s.indexOf('\n') >= 0 || s.indexOf('\r') >= 0)
		{
			return '"' + s.replace("\"", "\"\"") + '"';
		}
		return s;
	}

	/** Reads JSON or CSV text. Never throws: unreadable input gives an empty list. */
	public static List<Item> parse(String text)
	{
		List<Item> out = new ArrayList<>();
		if (text == null)
		{
			return out;
		}
		String t = text.startsWith("﻿") ? text.substring(1) : text;
		String trimmed = t.trim();
		if (trimmed.startsWith("[") || trimmed.startsWith("{"))
		{
			try
			{
				fromJson(new JsonParser().parse(trimmed), out);
				return out;
			}
			catch (RuntimeException e)
			{
				return out;
			}
		}
		fromCsv(t, out);
		return out;
	}

	private static void fromJson(JsonElement root, List<Item> out)
	{
		JsonElement list = root;
		if (root.isJsonObject())
		{
			JsonObject o = root.getAsJsonObject();
			if (o.has("blocklist"))
			{
				list = o.get("blocklist");
			}
			else if (o.has("favorites"))
			{
				list = o.get("favorites");
			}
			else if (o.has("rows"))
			{
				list = o.get("rows");
			}
			else if (o.has("items"))
			{
				list = o.get("items");
			}
		}
		if (!list.isJsonArray())
		{
			return;
		}
		for (JsonElement e : list.getAsJsonArray())
		{
			if (e.isJsonPrimitive())
			{
				String s = e.getAsString();
				addRow(out, 0, s);
			}
			else if (e.isJsonObject())
			{
				JsonObject o = e.getAsJsonObject();
				int id = 0;
				for (String k : new String[]{"id", "item_id", "itemId"})
				{
					if (o.has(k) && o.get(k).isJsonPrimitive())
					{
						try
						{
							id = (int) Double.parseDouble(o.get(k).getAsString().trim());
						}
						catch (NumberFormatException ex)
						{
							id = 0;
						}
						break;
					}
				}
				String name = o.has("name") && o.get("name").isJsonPrimitive() ? o.get("name").getAsString() : "";
				addRow(out, id, name);
			}
		}
	}

	private static void addRow(List<Item> out, int id, String name)
	{
		if (id > 0 || (name != null && !name.trim().isEmpty()))
		{
			out.add(new Item(id, name));
		}
	}

	private static void fromCsv(String text, List<Item> out)
	{
		boolean first = true;
		int idCol = 0;
		int nameCol = 1;
		for (List<String> row : csvRows(text))
		{
			if (row.isEmpty() || (row.size() == 1 && row.get(0).trim().isEmpty()))
			{
				continue;
			}
			if (first)
			{
				first = false;
				int hi = -1;
				int hn = -1;
				for (int c = 0; c < row.size(); c++)
				{
					String h = row.get(c).trim().toLowerCase(Locale.ROOT);
					if (h.equals("item_id") || h.equals("id") || h.equals("itemid"))
					{
						hi = c;
					}
					else if (h.equals("name") || h.equals("item") || h.equals("item_name"))
					{
						hn = c;
					}
				}
				if (hi >= 0 || hn >= 0)
				{
					idCol = hi;
					nameCol = hn;
					continue;
				}
				// no header: a single column is a name, two columns are id,name
				if (row.size() == 1)
				{
					idCol = -1;
					nameCol = 0;
				}
			}
			int id = 0;
			if (idCol >= 0 && idCol < row.size())
			{
				try
				{
					id = Integer.parseInt(row.get(idCol).trim());
				}
				catch (NumberFormatException e)
				{
					id = 0;
				}
			}
			String name = nameCol >= 0 && nameCol < row.size() ? row.get(nameCol) : "";
			addRow(out, id, name);
		}
	}

	/** Minimal RFC 4180 reader: quoted fields, doubled quotes, CR or LF line ends. */
	static List<List<String>> csvRows(String text)
	{
		List<List<String>> rows = new ArrayList<>();
		List<String> row = new ArrayList<>();
		StringBuilder cur = new StringBuilder();
		boolean quoted = false;
		for (int i = 0; i < text.length(); i++)
		{
			char c = text.charAt(i);
			if (quoted)
			{
				if (c == '"')
				{
					if (i + 1 < text.length() && text.charAt(i + 1) == '"')
					{
						cur.append('"');
						i++;
					}
					else
					{
						quoted = false;
					}
				}
				else
				{
					cur.append(c);
				}
			}
			else if (c == '"')
			{
				quoted = true;
			}
			else if (c == ',')
			{
				row.add(cur.toString());
				cur.setLength(0);
			}
			else if (c == '\n' || c == '\r')
			{
				if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n')
				{
					i++;
				}
				row.add(cur.toString());
				cur.setLength(0);
				rows.add(row);
				row = new ArrayList<>();
			}
			else
			{
				cur.append(c);
			}
		}
		if (cur.length() > 0 || !row.isEmpty())
		{
			row.add(cur.toString());
			rows.add(row);
		}
		return rows;
	}
}
