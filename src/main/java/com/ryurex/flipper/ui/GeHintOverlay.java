package com.ryurex.flipper.ui;

import com.ryurex.flipper.RyurexFlipperConfig;
import com.ryurex.flipper.tracking.GeHint;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import javax.inject.Inject;
import net.runelite.api.Client;
import net.runelite.api.widgets.Widget;
import net.runelite.client.ui.overlay.Overlay;
import net.runelite.client.ui.overlay.OverlayLayer;
import net.runelite.client.ui.overlay.OverlayPosition;

/** Shows the price or item name to type, above the Grand Exchange search and price prompts. Draws only. */
@lombok.extern.slf4j.Slf4j
public class GeHintOverlay extends Overlay
{
	private Rectangle loggedBounds;
	private final Client client;
	private final GeHint hint;
	private final RyurexFlipperConfig config;

	@Inject
	GeHintOverlay(Client client, GeHint hint, RyurexFlipperConfig config)
	{
		this.client = client;
		this.hint = hint;
		this.config = config;
		setPosition(OverlayPosition.DYNAMIC);
		setLayer(OverlayLayer.ABOVE_WIDGETS);
	}

	private static Color color(GeHint.Seg s)
	{
		switch (s.kind)
		{
			case GeHint.Seg.BUY:
				return Theme.OK;
			case GeHint.Seg.SELL:
				return Theme.BAD;
			case GeHint.Seg.NET:
				return s.value >= 0 ? Theme.OK : Theme.BAD;
			case GeHint.Seg.TYPE:
				return Theme.GOLD;
			default:
				return Theme.TEXT;
		}
	}

	@Override
	public Dimension render(Graphics2D g)
	{
		if (!config.geHint())
		{
			return null;
		}
		java.awt.Rectangle found = hint.searchResultBounds();
		if (found != null)
		{
			g.setColor(Theme.OK);
			g.setStroke(new java.awt.BasicStroke(2f));
			g.drawRoundRect(found.x, found.y, found.width - 1, found.height, 6, 6);
		}
		Widget anchor = hint.anchor();
		java.util.List<java.util.List<GeHint.Seg>> lines = anchor == null ? java.util.Collections.emptyList() : hint.lines();
		if (lines.isEmpty())
		{
			return null;
		}
		Rectangle b = anchor.getBounds();
		if (b == null)
		{
			return null;
		}
		FontMetrics fm = g.getFontMetrics();
		int labelW = 0;
		int valueW = 0;
		int single = 0;
		for (java.util.List<GeHint.Seg> l : lines)
		{
			if (l.get(0).kind != GeHint.Seg.LABEL)
			{
				int t = 0;
				for (GeHint.Seg sg : l)
				{
					t += fm.stringWidth(sg.text);
				}
				single = Math.max(single, t);
			}
			else
			{
				labelW = Math.max(labelW, fm.stringWidth(l.get(0).text));
				valueW = Math.max(valueW, fm.stringWidth(l.get(1).text));
			}
		}
		int w = Math.max(single, labelW + 14 + valueW) + 14;
		int lh = fm.getHeight();
		int h = lh * lines.size() + 8;
		boolean above = hint.abovePrompt();
		// search: just above the prompt. Offer window: to its right, in the scene, clear of the item and price boxes
		int x = above ? b.x + (b.width - w) / 2 : b.x + b.width + 8;
		int y = above ? b.y - h - 4 : b.y;
		x = Math.max(2, Math.min(x, client.getCanvasWidth() - w - 2));
		if (!above && b.x + b.width + 8 + w > client.getCanvasWidth())
		{
			// no room on the right: tuck it inside the window's top-right corner
			x = b.x + b.width - w - 6;
			y = b.y + 24;
		}
		if (log.isDebugEnabled() && !b.equals(loggedBounds))
		{
			loggedBounds = new Rectangle(b);
			log.debug("GE hint anchor {} card {}x{} at {},{}", b, w, h, x, y);
		}
		g.setColor(new java.awt.Color(0x21, 0x22, 0x2c, 225));
		g.fillRoundRect(x, y, w, h, 8, 8);
		g.setColor(Theme.ACCENT);
		g.drawRoundRect(x, y, w, h, 8, 8);
		int ly = y + fm.getAscent() + 4;
		for (java.util.List<GeHint.Seg> l : lines)
		{
			if (l.get(0).kind != GeHint.Seg.LABEL)
			{
				int t = 0;
				for (GeHint.Seg sg : l)
				{
					t += fm.stringWidth(sg.text);
				}
				int lx = x + (w - t) / 2;
				for (GeHint.Seg sg : l)
				{
					g.setColor(color(sg));
					g.drawString(sg.text, lx, ly);
					lx += fm.stringWidth(sg.text);
				}
			}
			else
			{
				g.setColor(Theme.MUTED);
				g.drawString(l.get(0).text, x + 7, ly);
				g.setColor(color(l.get(1)));
				g.drawString(l.get(1).text, x + w - 7 - fm.stringWidth(l.get(1).text), ly);
			}
			ly += lh;
		}
		return null;
	}
}
