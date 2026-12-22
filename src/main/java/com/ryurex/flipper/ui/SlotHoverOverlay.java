package com.ryurex.flipper.ui;

import com.ryurex.flipper.RyurexFlipperConfig;
import com.ryurex.flipper.api.MarketRow;
import com.ryurex.flipper.tracking.GeHint;
import com.ryurex.flipper.tracking.OfferSnapshot;
import com.ryurex.flipper.tracking.SlotBoard;
import com.ryurex.flipper.tracking.SlotVerdict;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import javax.inject.Inject;
import net.runelite.api.Client;
import net.runelite.api.GrandExchangeOfferState;
import net.runelite.api.Point;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.widgets.Widget;
import net.runelite.client.ui.FontManager;
import net.runelite.client.ui.overlay.Overlay;
import net.runelite.client.ui.overlay.OverlayLayer;
import net.runelite.client.ui.overlay.OverlayPosition;

/**
 * While the mouse is over a Grand Exchange offer slot, draws a detail card next to it: is the price competitive, your
 * price, the market prices (full numbers), how old things are and a 24h chart with your offer as a dashed line.
 * Draw-only: it reads the mouse position and the screen, and never clicks, types or changes anything.
 */
public class SlotHoverOverlay extends Overlay
{
	private static final int W = 280;
	private static final int CHART_H = 96;
	private static final DateTimeFormatter HOUR = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault());
	private static final Color PANEL = new Color(0x21, 0x22, 0x2c, 235);
	private static final Color OFFER_LINE = new Color(0x8b, 0xe9, 0xfd);

	private final Client client;
	private final SlotBoard board;
	private final GeHint geHint;
	private final RyurexFlipperConfig config;

	@Inject
	SlotHoverOverlay(Client client, SlotBoard board, GeHint geHint, RyurexFlipperConfig config)
	{
		this.client = client;
		this.board = board;
		this.geHint = geHint;
		this.config = config;
		setPosition(OverlayPosition.DYNAMIC);
		setLayer(OverlayLayer.ABOVE_WIDGETS);
	}

	@Override
	public Dimension render(Graphics2D g)
	{
		if (!config.slotHover())
		{
			return null;
		}
		Widget first = client.getWidget(InterfaceID.GeOffers.INDEX_0);
		if (first == null || first.isHidden())
		{
			return null;
		}
		Point mouse = client.getMouseCanvasPosition();
		if (mouse == null || mouse.getX() < 0)
		{
			return null;
		}
		for (int i = 0; i < SlotBoard.SLOTS; i++)
		{
			OfferSnapshot o = board.get(i);
			Widget w = i == 0 ? first : client.getWidget(InterfaceID.GeOffers.INDEX_0 + i);
			if (o == null || o.getItemId() <= 0 || w == null || w.isHidden())
			{
				continue;
			}
			Rectangle b = w.getBounds();
			if (b != null && b.contains(mouse.getX(), mouse.getY()))
			{
				draw(g, i, o, b);
				return null;
			}
		}
		return null;
	}

	private void draw(Graphics2D g, int slot, OfferSnapshot o, Rectangle slotBounds)
	{
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setFont(FontManager.getRunescapeSmallFont());
		FontMetrics fm = g.getFontMetrics();
		int lh = fm.getHeight() + 1;

		MarketRow m = board.price(o.getItemId());
		geHint.ensureLoaded(o.getItemId());
		GrandExchangeOfferState st = o.getState();
		boolean buying = st == GrandExchangeOfferState.BUYING || st == GrandExchangeOfferState.BOUGHT
			|| st == GrandExchangeOfferState.CANCELLED_BUY;
		boolean open = st == GrandExchangeOfferState.BUYING || st == GrandExchangeOfferState.SELLING;
		boolean done = st == GrandExchangeOfferState.BOUGHT || st == GrandExchangeOfferState.SOLD;

		// ---- verdict (title + one-line advice)
		String title;
		String advice = "";
		Color titleColor = Theme.TEXT;
		if (m == null)
		{
			title = "Loading prices...";
			titleColor = Theme.MUTED;
		}
		else if (open)
		{
			SlotVerdict v = SlotVerdict.of(buying, o.getPrice(), m.getBuy(), m.getSell());
			String side = buying ? "Buy" : "Sell";
			switch (v.getKind())
			{
				case COMPETITIVE:
					title = side + " offer is competitive";
					advice = "At or better than the market price";
					titleColor = Theme.OK;
					break;
				case UNDERCUT:
					title = side + " offer is not competitive";
					advice = buying ? "Set price to >= " + Fmt.exact(m.getBuy()) : "Set price to <= " + Fmt.exact(m.getSell());
					titleColor = Theme.BAD;
					break;
				default:
					title = "Check this price";
					advice = String.format("%+.1f%% from the market price", v.getRatio() * 100);
					titleColor = Theme.BAD;
					break;
			}
		}
		else if (done)
		{
			title = "Offer complete: collect it";
			titleColor = Theme.OK;
		}
		else
		{
			title = "Offer cancelled";
			titleColor = Theme.MUTED;
		}

		// ---- rows (label, value, value colour)
		String[][] rows;
		Color[] rowColors;
		long idle = board.idleMinutes(slot);
		String progress = o.getQuantitySold() + " / " + o.getTotalQuantity();
		if (m == null)
		{
			rows = new String[][]{{"Offer price", Fmt.exact(o.getPrice())}, {"State", st.name() + "  " + progress}};
			rowColors = new Color[]{Theme.GOLD, Theme.TEXT};
		}
		else
		{
			long ageS = m.getUpdated() > 0 ? Math.max(0, System.currentTimeMillis() / 1000 - m.getUpdated()) : -1;
			rows = new String[][]{
				{"Offer price", Fmt.exact(o.getPrice())},
				{"State", st.name() + "  " + progress},
				{"Lowest price (buy)", Fmt.exact(m.getBuy()) + " gp"},
				{"Highest price (sell)", Fmt.exact(m.getSell()) + " gp"},
				{"Profit each after tax", Fmt.signedExact(m.getMarginNet()) + " gp"},
				{"Offer last changed", idle <= 0 ? "just now" : idle + "m ago"},
				{"Market quote age", ageS < 0 ? "-" : (ageS < 90 ? ageS + "s" : ageS / 60 + "m") + " ago"},
			};
			rowColors = new Color[]{Theme.GOLD, Theme.TEXT, Theme.OK, Theme.BAD, Cards.profitColor(m.getMarginNet()), Theme.MUTED, Theme.MUTED};
		}

		List<List<Number>> pts = geHint.chart(o.getItemId());
		boolean chart = pts != null && pts.size() >= 2;
		int h = 8 + lh + (advice.isEmpty() ? 0 : lh) + 4 + rows.length * lh + 6 + (chart ? CHART_H + 30 : 0);

		// ---- placement: under the slot, flipped above it or pushed left when the card would leave the screen
		int cw = client.getCanvasWidth();
		int ch = client.getCanvasHeight();
		int x = Math.max(2, Math.min(slotBounds.x, cw - W - 2));
		int y = slotBounds.y + slotBounds.height + 4;
		if (y + h > ch - 2)
		{
			y = Math.max(2, slotBounds.y - h - 4);
		}

		g.setColor(PANEL);
		g.fillRoundRect(x, y, W, h, 8, 8);
		g.setColor(Theme.ACCENT);
		g.drawRoundRect(x, y, W, h, 8, 8);

		int ty = y + 4 + fm.getAscent();
		g.setFont(FontManager.getRunescapeBoldFont());
		FontMetrics bold = g.getFontMetrics();
		g.setColor(titleColor);
		g.drawString(title, x + (W - bold.stringWidth(title)) / 2, ty);
		g.setFont(FontManager.getRunescapeSmallFont());
		ty += lh;
		if (!advice.isEmpty())
		{
			g.setColor(Theme.MUTED);
			g.drawString(advice, x + (W - fm.stringWidth(advice)) / 2, ty);
			ty += lh;
		}
		ty += 4;
		for (int r = 0; r < rows.length; r++)
		{
			g.setColor(Theme.MUTED);
			g.drawString(rows[r][0], x + 8, ty);
			g.setColor(rowColors[r]);
			g.drawString(rows[r][1], x + W - 8 - fm.stringWidth(rows[r][1]), ty);
			ty += lh;
		}
		if (chart)
		{
			drawChart(g, pts, o.getPrice(), new Rectangle(x + 8, ty + 2, W - 16, CHART_H + 22), fm);
		}
	}

	/** 24h low (green) and high (red) lines, your offer as a dashed line, price axis on the left, time axis below. */
	static void drawChart(Graphics2D g, List<List<Number>> pts, long offer, Rectangle area, FontMetrics fm)
	{
		long lo = Long.MAX_VALUE;
		long hi = 0;
		long t0 = Long.MAX_VALUE;
		long t1 = 0;
		for (List<Number> p : pts)
		{
			long t = p.get(0).longValue();
			t0 = Math.min(t0, t);
			t1 = Math.max(t1, t);
			for (int k = 1; k <= 2; k++)
			{
				long v = p.get(k).longValue();
				if (v > 0)
				{
					lo = Math.min(lo, v);
					hi = Math.max(hi, v);
				}
			}
		}
		if (hi <= 0 || t1 <= t0)
		{
			return;
		}
		if (offer > 0)
		{
			lo = Math.min(lo, offer);
			hi = Math.max(hi, offer);
		}
		long pad = Math.max(1, (hi - lo) / 12);
		lo = Math.max(0, lo - pad);
		hi = hi + pad;
		String topLabel = Fmt.exact(hi);
		String botLabel = Fmt.exact(lo);
		int axisW = Math.max(fm.stringWidth(topLabel), fm.stringWidth(botLabel)) + 6;
		int px = area.x + axisW;
		int pw = area.width - axisW;
		int py = area.y;
		int ph = Math.max(20, area.height - 22);

		g.setColor(new Color(0x44, 0x47, 0x5a, 160));
		for (int k = 0; k <= 4; k++)
		{
			int gy = py + ph * k / 4;
			g.drawLine(px, gy, px + pw, gy);
			long val = hi - (hi - lo) * k / 4;
			g.setColor(Theme.MUTED);
			String lbl = Fmt.exact(val);
			g.drawString(lbl, area.x + axisW - 4 - fm.stringWidth(lbl), gy + fm.getAscent() / 2 - 1);
			g.setColor(new Color(0x44, 0x47, 0x5a, 160));
		}
		g.setStroke(new BasicStroke(1.4f));
		for (int series = 1; series <= 2; series++)
		{
			g.setColor(series == 1 ? Theme.OK : Theme.BAD);
			int lastX = -1;
			int lastY = -1;
			for (List<Number> p : pts)
			{
				long v = p.get(series).longValue();
				if (v <= 0)
				{
					continue;
				}
				int cx = px + (int) ((p.get(0).longValue() - t0) * pw / (t1 - t0));
				int cy = py + ph - (int) ((v - lo) * ph / (hi - lo));
				if (lastX >= 0)
				{
					g.drawLine(lastX, lastY, cx, cy);
				}
				lastX = cx;
				lastY = cy;
			}
		}
		if (offer > 0)
		{
			int oy = py + ph - (int) ((offer - lo) * ph / (hi - lo));
			g.setColor(OFFER_LINE);
			g.setStroke(new BasicStroke(1.2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, new float[]{5f, 4f}, 0f));
			g.drawLine(px, oy, px + pw, oy);
			g.setStroke(new BasicStroke(1f));
			g.drawString("Your offer", px + 2, Math.max(py + fm.getAscent(), oy - 3));
		}
		g.setStroke(new BasicStroke(1f));
		g.setColor(Theme.MUTED);
		for (int k = 0; k <= 4; k++)
		{
			String lbl = HOUR.format(Instant.ofEpochSecond(t0 + (t1 - t0) * k / 4));
			int lx = px + pw * k / 4 - fm.stringWidth(lbl) / 2;
			g.drawString(lbl, Math.max(area.x, Math.min(lx, area.x + area.width - fm.stringWidth(lbl))), py + ph + fm.getHeight());
		}
	}
}
