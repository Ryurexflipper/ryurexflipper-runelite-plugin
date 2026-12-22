package com.ryurex.flipper.ui;

import com.ryurex.flipper.RyurexFlipperConfig;
import com.ryurex.flipper.api.MarketRow;
import com.ryurex.flipper.tracking.GeHint;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.util.List;
import javax.inject.Inject;
import net.runelite.api.Client;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.gameval.VarPlayerID;
import net.runelite.api.widgets.Widget;
import net.runelite.client.ui.FontManager;
import net.runelite.client.ui.overlay.Overlay;
import net.runelite.client.ui.overlay.OverlayLayer;
import net.runelite.client.ui.overlay.OverlayPosition;

/**
 * While the "Set up offer" window is open and no prompt is showing, draws a 24h price chart over the chat box with
 * your current offer as a dashed line. It hides itself while you type a price or quantity so the game's own text stays
 * readable. Draw-only: nothing is clicked, typed or sent to the game.
 */
public class OfferChartOverlay extends Overlay
{
	private static final Color PANEL = new Color(0x21, 0x22, 0x2c, 238);

	private final Client client;
	private final GeHint geHint;
	private final RyurexFlipperConfig config;

	@Inject
	OfferChartOverlay(Client client, GeHint geHint, RyurexFlipperConfig config)
	{
		this.client = client;
		this.geHint = geHint;
		this.config = config;
		setPosition(OverlayPosition.DYNAMIC);
		setLayer(OverlayLayer.ABOVE_WIDGETS);
	}

	@Override
	public Dimension render(Graphics2D g)
	{
		if (!config.offerChart() || geHint.offerWindow() == null || geHint.promptOpen())
		{
			return null;
		}
		int id = client.getVarpValue(net.runelite.api.VarPlayer.CURRENT_GE_ITEM);
		if (id <= 0)
		{
			return null;
		}
		Widget chat = client.getWidget(InterfaceID.Chatbox.CHATAREA);
		if (chat == null || chat.isHidden())
		{
			return null;
		}
		Rectangle b = chat.getBounds();
		if (b == null || b.width < 120 || b.height < 90)
		{
			return null;
		}
		geHint.ensureLoaded(id);
		List<List<Number>> pts = geHint.chart(id);
		MarketRow m = geHint.cached(id);
		if (pts == null || pts.size() < 2)
		{
			return null;
		}
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setFont(FontManager.getRunescapeSmallFont());
		FontMetrics fm = g.getFontMetrics();

		Rectangle r = new Rectangle(b.x + 4, b.y + 2, b.width - 8, b.height - 4);
		g.setColor(PANEL);
		g.fillRoundRect(r.x, r.y, r.width, r.height, 8, 8);
		g.setColor(Theme.ACCENT);
		g.drawRoundRect(r.x, r.y, r.width, r.height, 8, 8);

		// header: what the chart is, and the two prices that matter, in full
		int hy = r.y + 4 + fm.getAscent();
		g.setColor(Theme.TEXT);
		g.drawString("Ryurex · 24h price", r.x + 8, hy);
		if (m != null)
		{
			String low = "Lowest (buy) " + Fmt.exact(m.getBuy());
			String high = "Highest (sell) " + Fmt.exact(m.getSell());
			int x = r.x + r.width - 8;
			g.setColor(Theme.BAD);
			x -= fm.stringWidth(high);
			g.drawString(high, x, hy);
			g.setColor(Theme.OK);
			x -= fm.stringWidth(low) + 14;
			g.drawString(low, x, hy);
		}
		long offer = client.getVarpLongValue(VarPlayerID.GE_NEWOFFER_PRICE);
		Rectangle area = new Rectangle(r.x + 8, r.y + fm.getHeight() + 8, r.width - 16, r.height - fm.getHeight() - 12);
		SlotHoverOverlay.drawChart(g, pts, offer, area, fm);
		return null;
	}
}
