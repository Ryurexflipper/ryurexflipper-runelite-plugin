package com.ryurex.flipper.ui;

import com.ryurex.flipper.RyurexFlipperConfig;
import com.ryurex.flipper.api.MarketRow;
import com.ryurex.flipper.tracking.AccountBook;
import com.ryurex.flipper.tracking.GeTaxRules;
import com.ryurex.flipper.tracking.OfferSnapshot;
import com.ryurex.flipper.tracking.RecipeBook;
import com.ryurex.flipper.tracking.SessionLog;
import com.ryurex.flipper.tracking.SlotBoard;
import com.ryurex.flipper.tracking.SlotVerdict;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.inject.Inject;
import net.runelite.api.Client;
import net.runelite.api.GrandExchangeOfferState;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.widgets.Widget;
import net.runelite.client.ui.overlay.Overlay;
import net.runelite.client.ui.overlay.OverlayLayer;
import net.runelite.client.ui.overlay.OverlayPosition;

/** Draws the current Ryurex buy/sell price and after-tax margin on each Grand Exchange slot while the GE is open. */
public class SlotOverlay extends Overlay
{
	private final Client client;
	private final SlotBoard board;
	private final RyurexFlipperConfig config;
	private final SessionLog session;
	private final RecipeBook recipes;
	private final AccountBook accounts;
	private final com.ryurex.flipper.tracking.TradeLog trades;

	@Inject
	SlotOverlay(Client client, SlotBoard board, RyurexFlipperConfig config, SessionLog session, RecipeBook recipes,
		AccountBook accounts, com.ryurex.flipper.tracking.TradeLog trades)
	{
		this.trades = trades;
		this.session = session;
		this.recipes = recipes;
		this.accounts = accounts;
		this.client = client;
		this.board = board;
		this.config = config;
		setPosition(OverlayPosition.DYNAMIC);
		setLayer(OverlayLayer.ABOVE_WIDGETS);
	}

	@Override
	public Dimension render(Graphics2D g)
	{
		if (!config.slotOverlay())
		{
			return null;
		}
		// Nothing to do while the offers screen is closed: slot 0 is on the same layer as the other seven.
		Widget first = client.getWidget(InterfaceID.GeOffers.INDEX_0);
		if (first == null || first.isHidden())
		{
			return null;
		}
		for (int i = 0; i < SlotBoard.SLOTS; i++)
		{
			OfferSnapshot o = board.get(i);
			Widget w = i == 0 ? first : client.getWidget(InterfaceID.GeOffers.INDEX_0 + i);
			if (o == null || w == null || w.isHidden())
			{
				continue;
			}
			Rectangle b = w.getBounds();
			if (b == null || b.width < 20)
			{
				continue;
			}
			MarketRow m = board.price(o.getItemId());
			if (m == null)
			{
				board.refreshPrices(false);   // still loading: asks again if it was missed, with a pause so it cannot hammer
			}
			long idle = board.idleMinutes(i);
			// The text only changes when the offer, its price row or the idle minute changes; rebuild then, not
			// every frame (snapshots and rows are replaced, never mutated, so identity is the right check).
			Built c = built[i];
			long cost = costBasis(o);
			if (c == null || c.offer != o || c.row != m || c.idle != idle || c.cost != cost)
			{
				c = new Built(o, m, idle, build(o, m, idle, cost), tintFor(o, m), cost, verdict(o, m));
				built[i] = c;
			}
			paintSlot(g, b, c.tint, o, board.ageSeconds(i));
			draw(g, b, c.lines, c.tint, false);
			drawVerdict(g, b, c.verdict);
		}
		return null;
	}

	/** One slot's rendered lines with the inputs they were built from. */
	private static final class Built
	{
		final OfferSnapshot offer;
		final MarketRow row;
		final long idle;
		final List<List<Part>> lines;
		/** Green when the offer is fine or finished, red when its price is off the market, null when unknown. */
		final Color tint;
		final long cost;
		/** Verdict drawn inside the slot under the item icon (open offers only), null otherwise. */
		final Part verdict;

		Built(OfferSnapshot offer, MarketRow row, long idle, List<List<Part>> lines, Color tint, long cost, Part verdict)
		{
			this.verdict = verdict;
			this.cost = cost;
			this.tint = tint;
			this.offer = offer;
			this.row = row;
			this.idle = idle;
			this.lines = lines;
		}
	}

	private final Built[] built = new Built[SlotBoard.SLOTS];

	/** Verdict colour for the whole slot: same rule as the hover card and the card text. */
	private static Color tintFor(OfferSnapshot o, MarketRow m)
	{
		GrandExchangeOfferState st = o.getState();
		if (st == GrandExchangeOfferState.BOUGHT || st == GrandExchangeOfferState.SOLD)
		{
			return Theme.OK;
		}
		boolean open = st == GrandExchangeOfferState.BUYING || st == GrandExchangeOfferState.SELLING;
		if (!open || m == null)
		{
			return null;
		}
		boolean buying = st == GrandExchangeOfferState.BUYING;
		return SlotVerdict.of(buying, o.getPrice(), m.getBuy(), m.getSell()).getKind() == SlotVerdict.Kind.COMPETITIVE
			? Theme.OK : Theme.BAD;
	}

	/** Coloured outline around the whole slot (inside stays clear), plus the running offer timer in its top left corner. */
	private static void paintSlot(Graphics2D g, Rectangle b, Color tint, OfferSnapshot o, long ageSeconds)
	{
		if (tint == null)
		{
			return;
		}
		java.awt.Stroke old = g.getStroke();
		g.setStroke(new java.awt.BasicStroke(2f));
		g.setColor(new Color(tint.getRed(), tint.getGreen(), tint.getBlue(), 230));
		g.drawRoundRect(b.x + 1, b.y + 1, b.width - 3, b.height - 3, 6, 6);
		g.setStroke(old);
		GrandExchangeOfferState st = o.getState();
		if (st == GrandExchangeOfferState.BUYING || st == GrandExchangeOfferState.SELLING)
		{
			long h = ageSeconds / 3600;
			long mi = ageSeconds / 60 % 60;
			long sec = ageSeconds % 60;
			// mm:ss under an hour, h:mm:ss after; top left, clear of the game's centred "Buy"/"Sell" title
			String t = h > 0 ? h + (mi < 10 ? ":0" : ":") + mi + (sec < 10 ? ":0" : ":") + sec
				: (mi < 10 ? "0" : "") + mi + (sec < 10 ? ":0" : ":") + sec;
			FontMetrics fm = g.getFontMetrics();
			int tx = b.x + 5;
			int ty = b.y + fm.getAscent() + 3;
			g.setColor(Color.BLACK);
			g.drawString(t, tx + 1, ty + 1);
			g.setColor(tint);
			g.drawString(t, tx, ty);
		}
	}

	/**
	 * What one item of a sell offer cost you: the tracked recipe that makes it (inputs bought for the output), else the
	 * average price of the stock you hold of it. 0 when unknown, then no profit is shown.
	 */
	private long costBasis(OfferSnapshot o)
	{
		GrandExchangeOfferState st = o.getState();
		if (st != GrandExchangeOfferState.SELLING && st != GrandExchangeOfferState.SOLD)
		{
			return 0;
		}
		for (RecipeBook.Recipe r : recipes.snapshot())
		{
			if (r.makes(o.getItemId()) && r.costPerOutput() > 0)
			{
				return r.costPerOutput();
			}
		}
		long held = session.heldCost(accounts.current(), o.getItemId());
		if (held > 0)
		{
			return held;
		}
		long fromHistory = trades.heldCost(accounts.current(), o.getItemId());
		if (fromHistory > 0)
		{
			return fromHistory;
		}
		// bought before the plugin was watching: a buy offer of the same item still sitting in another slot has the price
		for (int k = 0; k < SlotBoard.SLOTS; k++)
		{
			OfferSnapshot other = board.get(k);
			if (other != null && other.getItemId() == o.getItemId() && other.getQuantitySold() > 0
				&& (other.getState() == GrandExchangeOfferState.BOUGHT || other.getState() == GrandExchangeOfferState.BUYING))
			{
				return other.getSpent() / other.getQuantitySold();
			}
		}
		return 0;
	}

	private static List<List<Part>> build(OfferSnapshot o, MarketRow m, long idle, long cost)
	{
		List<List<Part>> lines = new ArrayList<>();
		if (m == null)
		{
			lines.add(parts(new Part("Ryurex: loading", Theme.MUTED)));
		}
		else
		{
			boolean buying = o.getState() == GrandExchangeOfferState.BUYING
				|| o.getState() == GrandExchangeOfferState.BOUGHT || o.getState() == GrandExchangeOfferState.CANCELLED_BUY;
			// line 1: the market, buy green and sell red, always side by side (shrunk to fit, never split)
			lines.add(parts(new Part("B " + Fmt.exact(m.getBuy()), Theme.OK),
				new Part(" S " + Fmt.exact(m.getSell()), Theme.BAD)));
			// the verdict (Competitive / Undercut / Check) is drawn inside the slot, see drawVerdict
			// line 2: profit per item after tax, plus your own profit on a sell offer (exact gp), on one compact row
			List<Part> second = new ArrayList<>();
			second.add(new Part("Margin " + Fmt.signedExact(m.getMarginNet()), Cards.profitColor(m.getMarginNet())));
			if (cost > 0 && !buying)
			{
				int sold = o.getQuantitySold();
				long each = sold > 0 ? o.getSpent() / sold : o.getPrice();
				long total = (each - GeTaxRules.taxPerItem(o.getItemId(), each) - cost) * (sold > 0 ? sold : o.getTotalQuantity());
				second.add(new Part("  " + (sold > 0 ? "You " : "Est ") + Fmt.signedExact(total),
					total >= 0 ? Theme.OK : Theme.BAD));
			}
			lines.add(second);
		}
		return lines;
	}

	/** How your open offer's price compares with the market; null for finished offers or while prices load. */
	private static Part verdict(OfferSnapshot o, MarketRow m)
	{
		boolean open = o.getState() == GrandExchangeOfferState.BUYING || o.getState() == GrandExchangeOfferState.SELLING;
		if (m == null || !open)
		{
			return null;
		}
		boolean buying = o.getState() == GrandExchangeOfferState.BUYING;
		SlotVerdict v = SlotVerdict.of(buying, o.getPrice(), m.getBuy(), m.getSell());
		switch (v.getKind())
		{
		case CHECK:
			return new Part("Check " + String.format("%+.1f%%", v.getRatio() * 100), Theme.BAD);
		case UNDERCUT:
			return new Part((buying ? "Outbid " : "Undercut ") + Fmt.signedExact(v.getDiff()), Theme.WARN);
		default:
			return new Part("Competitive", Theme.OK);
		}
	}

	/** Verdict text inside the slot, left aligned under the item icon and above the progress bar; shrinks to fit. */
	private static void drawVerdict(Graphics2D g, Rectangle b, Part p)
	{
		if (p == null)
		{
			return;
		}
		java.awt.Font old = g.getFont();
		java.awt.Font f = old;
		while (g.getFontMetrics(f).stringWidth(p.text) > b.width - 10 && f.getSize2D() > 8f)
		{
			f = f.deriveFont(f.getSize2D() - 1f);
		}
		g.setFont(f);
		int x = b.x + 5;
		int y = b.y + (int) (b.height * 0.70);
		g.setColor(Color.BLACK);
		g.drawString(p.text, x + 1, y + 1);
		g.setColor(p.color);
		g.drawString(p.text, x, y);
		g.setFont(old);
	}

	/** A coloured piece of text on one line. */
	private static final class Part
	{
		final String text;
		/** Shorter wording used only when the full text does not fit the slot; same as text when there is none. */
		final String shortText;
		final Color color;

		Part(String text, Color color)
		{
			this(text, text, color);
		}

		Part(String text, String shortText, Color color)
		{
			this.text = text;
			this.shortText = shortText;
			this.color = color;
		}
	}

	private static List<Part> parts(Part... p)
	{
		return new ArrayList<>(Arrays.asList(p));
	}

	/**
	 * Compact strip INSIDE the slot, anchored to its bottom edge (clear of the item icon, name, title and progress bar and
	 * never extending outside the slot, so neighbouring rows cannot overlap). Background only behind the text rows.
	 * Rows shrink to fit (down to 7pt) so exact amounts are never rounded; the hover card has the full detail.
	 */
	private static void draw(Graphics2D g, Rectangle b, List<List<Part>> lines, Color border, boolean above)
	{
		FontMetrics fm = g.getFontMetrics();
		int pad = 3;
		int w = b.width - 6;
		int avail = w - 2 * pad;
		int rowH = fm.getHeight() - 2;
		int h = rowH * lines.size() + 3;
		int x = b.x + 3;
		int y = b.y + b.height - h - 3;
		g.setColor(new Color(0x14, 0x15, 0x1c, 200));
		g.fillRoundRect(x, y, w, h, 5, 5);
		if (border != null)
		{
			g.setColor(new Color(border.getRed(), border.getGreen(), border.getBlue(), 200));
			g.drawRoundRect(x, y, w, h, 5, 5);
		}
		java.awt.Font old = g.getFont();
		int ly = y + 2 + fm.getAscent() - 1;
		for (List<Part> line : lines)
		{
			java.awt.Font f = old;
			while (width(g.getFontMetrics(f), line, line.size()) > avail && f.getSize2D() > 7f)
			{
				f = f.deriveFont(f.getSize2D() - 1f);
			}
			g.setFont(f);
			FontMetrics lf = g.getFontMetrics();
			int lx = x + Math.max(pad, (w - width(lf, line, line.size())) / 2);
			for (Part p : line)
			{
				g.setColor(p.color);
				g.drawString(p.text, lx, ly);
				lx += lf.stringWidth(p.text);
			}
			ly += rowH;
		}
		g.setFont(old);
	}

	private static int width(FontMetrics fm, List<Part> line, int n)
	{
		int t = 0;
		for (int k = 0; k < n; k++)
		{
			t += fm.stringWidth(line.get(k).text);
		}
		return t;
	}
}
