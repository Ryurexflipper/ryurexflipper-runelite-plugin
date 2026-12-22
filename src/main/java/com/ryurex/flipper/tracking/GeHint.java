package com.ryurex.flipper.tracking;

import com.ryurex.flipper.api.ItemPage;
import com.ryurex.flipper.api.MarketRow;
import com.ryurex.flipper.api.RyurexApiClient;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import javax.inject.Inject;
import javax.inject.Singleton;
import com.ryurex.flipper.ui.Fmt;
import net.runelite.api.Client;
import net.runelite.api.VarPlayer;
import net.runelite.api.Varbits;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.gameval.VarPlayerID;
import net.runelite.api.widgets.Widget;
import lombok.extern.slf4j.Slf4j;
import net.runelite.client.util.Text;

/**
 * Works out what to show next to the Grand Exchange windows: for whatever item the Grand Exchange has open, the Ryurex
 * buy and sell price and margin, and the price to type at the price prompt. Prices for items the panel has not shown are
 * fetched in the background. Read only: it never writes into the game or the chat box; you type the value yourself.
 */
@Slf4j
@Singleton
public class GeHint
{
	private static final int SELL = 1;
	private static final long TTL_MS = 60_000;

	@Inject
	private Client client;

	@Inject
	private RyurexApiClient api;

	@Inject
	private BuyLimits limits;

	@Inject
	private AccountBook accounts;

	private final Map<Integer, MarketRow> cache = new ConcurrentHashMap<>();
	private final Map<Integer, List<List<Number>>> charts = new ConcurrentHashMap<>();
	private final Map<Integer, Long> asked = new ConcurrentHashMap<>();
	private volatile String searchName = "";
	private volatile int searchId;

	/** Called by the panel when an item is shown: remembers it and its prices. */
	public void target(MarketRow row, String name)
	{
		searchName = name == null ? "" : name;
		searchId = row == null ? 0 : row.getId();
		if (row != null)
		{
			cache.put(row.getId(), row);
			limits.learn(row.getId(), name);
			asked.put(row.getId(), System.currentTimeMillis());
		}
	}

	/** The chatbox prompt widget that is showing, or null. The title can sit in either text slot. */
	private Widget prompt()
	{
		Widget a = client.getWidget(InterfaceID.Chatbox.MES_TEXT);
		if (a != null && !a.isHidden() && a.getText() != null && !a.getText().isEmpty())
		{
			return a;
		}
		Widget b = client.getWidget(InterfaceID.Chatbox.MES_TEXT2);
		return b != null && !b.isHidden() && b.getText() != null && !b.getText().isEmpty() ? b : null;
	}

	/** Prompt text memoised for one client cycle (20 ms): the overlay asks for it several times per frame. */
	private int promptCycle = -1;
	private String promptCached = "";

	private String promptText()
	{
		int cycle = client.getGameCycle();
		if (cycle == promptCycle)
		{
			return promptCached;
		}
		Widget a = client.getWidget(InterfaceID.Chatbox.MES_TEXT);
		Widget b = client.getWidget(InterfaceID.Chatbox.MES_TEXT2);
		String ta = a != null && !a.isHidden() && a.getText() != null ? a.getText() : "";
		String tb = b != null && !b.isHidden() && b.getText() != null ? b.getText() : "";
		promptCached = Text.removeTags(ta + " " + tb).toLowerCase();
		promptCycle = cycle;
		return promptCached;
	}

	/** True while the "What would you like to buy?" search is open. */
	public boolean searching()
	{
		return promptText().contains("like to buy");
	}

	/** Item id the GE offer setup showed last tick; 0 when none. Used to spot a newly chosen item. */
	private int lastSeen;

	/**
	 * Call each game tick on the client thread. Returns the item id the moment a different item becomes the one
	 * in the Grand Exchange offer setup (picked from the buy search, or chosen from the inventory to sell),
	 * otherwise 0. Reads game state only.
	 */
	public int newlyOpened()
	{
		Widget setup = client.getWidget(InterfaceID.GeOffers.SETUP);
		// the setup panel is loaded whenever the offer screen exists; its hidden flag flips while the buy search is open
		int id = setup == null ? 0 : client.getVarpValue(VarPlayer.CURRENT_GE_ITEM);
		if (id <= 0)
		{
			lastSeen = 0;
			return 0;
		}
		if (id == lastSeen)
		{
			return 0;
		}
		lastSeen = id;
		if (searching())
		{
			// the buy search is open and the value may still be the previous item; wait for the real pick
			return 0;
		}
		log.debug("GE item chosen id={} setupHidden={}", id, setup.isHidden());
		return id;
	}

	public Widget offerWindow()
	{
		Widget setup = client.getWidget(InterfaceID.GeOffers.SETUP);
		return setup != null && !setup.isHidden() ? setup : null;
	}

	/** The widget the hint belongs to: the search prompt, or the offer window. Null when neither is open. */
	public Widget anchor()
	{
		if (abovePrompt())
		{
			return prompt();
		}
		return offerWindow();
	}

	/** True when the hint belongs in the chat box (item search or price prompt) rather than beside the offer window. */
	public boolean abovePrompt()
	{
		return searching() || ((isPricePrompt() || isQuantityPrompt()) && offerWindow() != null);
	}

	/**
	 * Where the panel's item sits in the Grand Exchange search results, or null when the search is not open or the item
	 * is not in the list (or scrolled out of view). Used only to draw a frame around it; the click stays yours.
	 */
	public java.awt.Rectangle searchResultBounds()
	{
		int want = searchId;
		if (want <= 0 || !promptText().contains("like to buy"))
		{
			return null;
		}
		Widget list = client.getWidget(InterfaceID.Chatbox.MES_LAYER_SCROLLCONTENTS);
		Widget view = client.getWidget(InterfaceID.Chatbox.MES_LAYER_SCROLLAREA);
		if (list == null || list.isHidden() || view == null)
		{
			return null;
		}
		Widget[] kids = list.getDynamicChildren();
		if (kids == null)
		{
			return null;
		}
		java.awt.Rectangle vb = view.getBounds();
		for (int i = 0; i < kids.length; i++)
		{
			Widget w = kids[i];
			if (w == null || w.getItemId() != want)
			{
				continue;
			}
			// frame just this result: the icon plus its name text, not the whole list
			java.awt.Rectangle cell = new java.awt.Rectangle(w.getBounds());
			for (int j = Math.max(0, i - 2); j <= Math.min(kids.length - 1, i + 2); j++)
			{
				Widget n = kids[j];
				if (n != null && j != i && n.getBounds() != null && n.getText() != null && !n.getText().isEmpty()
					&& Math.abs(n.getBounds().y - w.getBounds().y) < 30 && n.getBounds().x >= w.getBounds().x - 4
					&& n.getBounds().x < w.getBounds().x + 60)
				{
					cell = cell.union(n.getBounds());
				}
			}
			cell.grow(3, 2);
			return vb.contains(cell) ? cell : null;
		}
		return null;
	}

	/** One coloured piece of a hint line. */
	public static final class Seg
	{
		public static final int TEXT = 0;
		public static final int BUY = 1;
		public static final int SELL = 2;
		public static final int NET = 3;
		public static final int TYPE = 4;
		public static final int LABEL = 5;

		public final String text;
		public final int kind;
		public final long value;

		Seg(String text, int kind, long value)
		{
			this.text = text;
			this.kind = kind;
			this.value = value;
		}
	}

	/**
	 * Lines to draw: a single piece for a plain note, or a label and a value for a table row. Empty when nothing should
	 * show. Client thread only.
	 */
	// The card's text only changes with these inputs; the overlay asks every frame, so rebuild only on change.
	private List<List<Seg>> linesCached = new ArrayList<>();
	private String keyPrompt = "";
	private String keySearchName = "";
	private int keyItem = -1;
	private int keySearch = -1;
	private boolean keySell;
	private boolean keyWindow;
	private MarketRow keyRow;
	private long keyBought = -1;
	private long keyOffer = -1;
	private long curOffer;
	private long keyCoins = -1;

	public List<List<Seg>> lines()
	{
		String prompt = promptText();
		int id = client.getVarpValue(VarPlayer.CURRENT_GE_ITEM);
		boolean sell = client.getVarbitValue(Varbits.GE_OFFER_CREATION_TYPE) == SELL;
		boolean window = offerWindow() != null;
		MarketRow m = id > 0 ? cache.get(id) : null;
		long bought = id > 0 ? limits.bought(accounts.current(), id) : 0;
		long coins = coins();
		curOffer = id > 0 ? client.getVarpLongValue(VarPlayerID.GE_NEWOFFER_PRICE) : 0;
		if (id > 0 && window)
		{
			load(id); // once per TTL: keeps prices fresh while the same prompt stays open
		}
		if (prompt.equals(keyPrompt) && id == keyItem && sell == keySell && window == keyWindow && m == keyRow
			&& bought == keyBought && coins == keyCoins && curOffer == keyOffer && searchId == keySearch && searchName.equals(keySearchName))
		{
			return linesCached;
		}
		keyPrompt = prompt;
		keyItem = id;
		keySell = sell;
		keyWindow = window;
		keyRow = m;
		keyBought = bought;
		keyCoins = coins;
		keyOffer = curOffer;
		keySearch = searchId;
		keySearchName = searchName;
		linesCached = buildLines();
		return linesCached;
	}

	private List<List<Seg>> buildLines()
	{
		List<List<Seg>> out = new ArrayList<>();
		if (searching())
		{
			if (!searchName.isEmpty())
			{
				out.add(row(new Seg("Ryurex: " + searchName, Seg.TEXT, 0)));
			}
			return out;
		}
		if (offerWindow() == null)
		{
			return out;
		}
		int id = client.getVarpValue(VarPlayer.CURRENT_GE_ITEM);
		if (id <= 0)
		{
			return out;
		}
		MarketRow m = cache.get(id);
		load(id);
		if (m == null)
		{
			out.add(row(new Seg("Ryurex: loading prices", Seg.TEXT, 0)));
			return out;
		}
		boolean selling = client.getVarbitValue(Varbits.GE_OFFER_CREATION_TYPE) == SELL;
		long tax = Math.max(0, m.getMargin() - m.getMarginNet());
		if (isQuantityPrompt() && !selling)
		{
			long limit = m.getLimit();
			long bought = limits.bought(accounts.current(), id);
			long left = limit > 0 ? limits.remaining(accounts.current(), id, limit) : 0;
			long coins = coins();
			long afford = m.getBuy() > 0 ? coins / m.getBuy() : 0;
			long max = limit > 0 ? Math.min(left, afford) : afford;
			out.add(row(new Seg("Buy limit " + Fmt.exact(limit) + (bought > 0 ? "  bought " + Fmt.exact(bought) : ""), Seg.TEXT, 0)));
			out.add(row(new Seg("Limit left " + (limit > 0 ? Fmt.exact(left) : "unknown")
				+ (bought > 0 ? " (" + limitReset(id) + ")" : ""), left > 0 ? Seg.BUY : Seg.SELL, 0)));
			out.add(row(new Seg("You can afford " + Fmt.exact(afford), Seg.TEXT, 0)));
			out.add(row(new Seg("Max to buy: " + Fmt.exact(max), Seg.TYPE, 0)));
			return out;
		}
		if (isQuantityPrompt())
		{
			// A sell quantity has no limit to track: nothing useful to say, so the card stays empty.
			return out;
		}
		if (isPricePrompt())
		{
			// Same verdict as the slot cards, for the price in your offer box right now (before you type a new one).
			String side = selling ? "Sell" : "Buy";
			if (curOffer > 0)
			{
				SlotVerdict v = SlotVerdict.of(!selling, curOffer, m.getBuy(), m.getSell());
				boolean good = v.getKind() == SlotVerdict.Kind.COMPETITIVE;
				String title = v.getKind() == SlotVerdict.Kind.CHECK
					? String.format("Check this price %+.1f%%", v.getRatio() * 100)
					: side + " offer is " + (good ? "competitive" : "not competitive");
				out.add(row(new Seg(title, good ? Seg.BUY : Seg.SELL, 0)));
			}
			out.add(row(new Seg(selling ? "Set price to <= " + Fmt.exact(m.getSell()) : "Set price to >= " + Fmt.exact(m.getBuy()), Seg.TYPE, 0)));
			out.add(row(new Seg("Lowest " + Fmt.exact(m.getBuy()), Seg.BUY, 0), new Seg("   Highest " + Fmt.exact(m.getSell()), Seg.SELL, 0)));
			out.add(row(new Seg("Profit " + Fmt.signedExact(m.getMarginNet()) + " each after " + Fmt.exact(tax) + " tax", Seg.NET, m.getMarginNet())));
			return out;
		}
		out.add(row(new Seg("Buy (lowest)", Seg.LABEL, 0), new Seg(Fmt.exact(m.getBuy()), Seg.BUY, 0)));
		out.add(row(new Seg("Sell (highest)", Seg.LABEL, 0), new Seg(Fmt.exact(m.getSell()), Seg.SELL, 0)));
		out.add(row(new Seg("Tax (2%)", Seg.LABEL, 0), new Seg(Fmt.exact(tax), Seg.TYPE, 0)));
		out.add(row(new Seg("Profit each", Seg.LABEL, 0), new Seg(Fmt.signedExact(m.getMarginNet()), Seg.NET, m.getMarginNet())));
		if (!selling && m.getLimit() > 0)
		{
			out.add(row(new Seg("Limit left", Seg.LABEL, 0), new Seg(Fmt.exact(limits.remaining(accounts.current(), id, m.getLimit())), Seg.TEXT, 0)));
		}
		if (isPricePrompt())
		{
			out.add(row(new Seg(selling ? "Type sell price" : "Type buy price", Seg.LABEL, 0),
				new Seg(String.valueOf(selling ? m.getSell() : m.getBuy()), Seg.TYPE, 0)));
		}
		return out;
	}

	/** True while any of the offer text prompts (item search, price, quantity) is open in the chat box. */
	public boolean promptOpen()
	{
		return searching() || isPricePrompt() || isQuantityPrompt();
	}

	private boolean isQuantityPrompt()
	{
		return promptText().contains("how many do you wish");
	}

	/** Coins in your inventory, read from the game's own item list. Client thread only. */
	private long coins()
	{
		net.runelite.api.ItemContainer inv = client.getItemContainer(net.runelite.api.InventoryID.INVENTORY);
		return inv == null ? 0 : inv.count(net.runelite.api.gameval.ItemID.COINS);
	}

	private String limitReset(int id)
	{
		long mins = (limits.secondsLeft(accounts.current(), id) + 59) / 60;
		return "resets in " + (mins >= 60 ? (mins / 60) + "h " + (mins % 60) + "m" : mins + "m");
	}

	private boolean isPricePrompt()
	{
		return promptText().contains("set a price");
	}

	private static List<Seg> row(Seg... s)
	{
		return java.util.Arrays.asList(s);
	}

	/** The loaded price row for an item, or null when it has not arrived yet. */
	/** The mode changed (main game / Hardcore): cached prices belong to the other economy, drop them. */
	public void clearCache()
	{
		cache.clear();
	}

	public MarketRow cached(int id)
	{
		return cache.get(id);
	}

	/** 24h price points [time, low, high] for an item once loaded, else empty. */
	public List<List<Number>> chart(int id)
	{
		List<List<Number>> c = charts.get(id);
		return c == null ? java.util.Collections.emptyList() : c;
	}

	/** Ask for this item's prices and chart if they are not fresh (cheap to call every frame; the request is rate-limited). */
	public void ensureLoaded(int id)
	{
		load(id);
	}

	private void load(int id)
	{
		long now = System.currentTimeMillis();
		Long last = asked.get(id);
		if (last != null && now - last < TTL_MS)
		{
			return;
		}
		asked.put(id, now);
		Map<String, String> q = new HashMap<>();
		q.put("id", String.valueOf(id));
		q.put("range", "24h");
		api.get("api/v1/plugin/item", q, "", ItemPage.class, r ->
		{
			if (r.isOk() && r.getValue() != null && r.getValue().getItem() != null)
			{
				cache.put(id, r.getValue().getItem());
				if (r.getValue().getChart() != null)
				{
					charts.put(id, r.getValue().getChart().getPoints());
				}
				limits.learn(id, r.getValue().getItem().getName());
			}
		});
	}
}
