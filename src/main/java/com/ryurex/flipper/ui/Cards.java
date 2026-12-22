package com.ryurex.flipper.ui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import net.runelite.client.util.LinkBrowser;

/** Small building blocks: item cards (icon + 3 text lines) and colours for grades/trends/profit. */
final class Cards
{
	private Cards()
	{
	}

	static Color gradeColor(String grade)
	{
		if (grade == null)
		{
			return Theme.MUTED;
		}
		switch (grade)
		{
			case "S":
				return Theme.WARN;
			case "A":
				return Theme.OK;
			case "B":
				return Theme.ACCENT;
			case "D":
				return Theme.BAD;
			default:
				return Theme.MUTED;
		}
	}

	static Color trendColor(String tone)
	{
		if ("bull".equals(tone))
		{
			return Theme.OK;
		}
		if ("bear".equals(tone))
		{
			return Theme.BAD;
		}
		return Theme.MUTED;
	}

	static Color profitColor(long v)
	{
		return v > 0 ? Theme.OK : v < 0 ? Theme.BAD : Theme.MUTED;
	}

	/** What a click on an item row does; the account panel swaps this to open the Item tab. */
	static volatile java.util.function.BiConsumer<Integer, String> opener =
		(id, n) -> LinkBrowser.browse(Fmt.itemUrl(n));

	/** Menu text for the favourite action: "Add X to favorites" or "Remove X from favorites". */
	static String favoriteLabel(String name, boolean isFavorite)
	{
		return isFavorite ? "Remove " + name + " from favorites" : "Add " + name + " to favorites";
	}

	/** Right-click entry that stars or unstars the item in the single Favorites store (syncs to the account). */
	static javax.swing.JMenuItem favoriteItem(javax.swing.JPopupMenu menu, com.ryurex.flipper.tracking.Favorites favorites, String name)
	{
		javax.swing.JMenuItem item = new javax.swing.JMenuItem(favoriteLabel(name, favorites.contains(name)));
		// Favorites.set talks to the network off the EDT; the listener on Favorites refreshes the stars
		item.addActionListener(e -> favorites.set(name, !favorites.contains(name), state -> { }));
		// the card outlives many favourite changes, so re-read the state each time the menu opens
		menu.addPopupMenuListener(new javax.swing.event.PopupMenuListener()
		{
			@Override
			public void popupMenuWillBecomeVisible(javax.swing.event.PopupMenuEvent e)
			{
				item.setText(favoriteLabel(name, favorites.contains(name)));
			}

			@Override
			public void popupMenuWillBecomeInvisible(javax.swing.event.PopupMenuEvent e)
			{
			}

			@Override
			public void popupMenuCanceled(javax.swing.event.PopupMenuEvent e)
			{
			}
		});
		return item;
	}

	/** Wraps long text to the panel width instead of running off the right edge. */
	static String wrap(String text)
	{
		return "<html><body style='width:185px'>" + ConnectPanel.escape(text) + "</body></html>";
	}

	static JLabel text(String s, Color c)
	{
		JLabel l = new JLabel(s);
		l.setFont(Theme.body());
		l.setForeground(c);
		return l;
	}

	/**
	 * Compact row: small item icon, name with a badge on the right, and one detail line (left text, right text).
	 * Clicking shows the item in the Item tab.
	 */
	static JPanel itemCard(IconCache icons, int itemId, String name, JLabel badge, JLabel left, JLabel right,
		String tooltip)
	{
		return itemCard(icons, itemId, name, badge, left, right, tooltip, () -> opener.accept(itemId, name));
	}

	/** Same row, but a left click runs {@code onClick} instead of opening the Item tab. */
	static JPanel itemCard(IconCache icons, int itemId, String name, JLabel badge, JLabel left, JLabel right,
		String tooltip, Runnable onClick)
	{
		return itemCard(icons, itemId, name, badge, left, right, null, tooltip, onClick);
	}

	/** Three-line row: name and badge, then {@code left}/{@code right}, then {@code third} (profit and percent). */
	static JPanel itemCard3(IconCache icons, int itemId, String name, JLabel badge, JLabel left, JLabel right,
		JLabel third, String tooltip)
	{
		return itemCard(icons, itemId, name, badge, left, right, third, tooltip, () -> opener.accept(itemId, name));
	}

	/** "B 1.2M  S 1.6M  tax 32K" with buy green, sell red and the tax in orange. */
	static JLabel priceLine(long buy, long sell, long tax)
	{
		// a long line wraps into the row below and the two overprint; the tax is in the tooltip anyway
		if (Fmt.gp(buy).length() + Fmt.gp(sell).length() + Fmt.gp(tax).length() > 20)
		{
			tax = 0;
		}
		String h = "<html><span style='color:" + hex(Theme.OK) + "'>B " + Fmt.gp(buy) + "</span>&nbsp; "
			+ "<span style='color:" + hex(Theme.BAD) + "'>S " + Fmt.gp(sell) + "</span>"
			+ (tax > 0 ? "&nbsp; <span style='color:" + hex(Theme.GOLD) + "'>tax " + Fmt.gp(tax) + "</span>" : "")
			+ "</html>";
		JLabel l = new JLabel(h);
		l.setFont(Theme.body());
		l.setForeground(Theme.TEXT);
		return l;
	}

	/** One finished flip as an item card (icon, name, profit badge, qty x buy / sell, age). Same look in Tracking and Item. */
	static JPanel flipCard(IconCache icons, com.ryurex.flipper.tracking.FlipLog flipLog,
		com.ryurex.flipper.tracking.AccountBook accounts, com.ryurex.flipper.tracking.FlipLog.Flip f, long now)
	{
		String name = flipLog.name(f.itemId);
		long each = f.qty > 0 ? f.profit / f.qty : f.profit;
		JLabel badge = text(Fmt.signedGp(each) + " each" + (f.manual ? " · Manual" : f.recipe ? " · Recipe" : ""), profitColor(f.profit));
		JLabel left = text(Fmt.exact(f.qty) + " items · " + Fmt.signedExact(f.profit), profitColor(f.profit));
		JLabel third = text("Buy " + Fmt.exact(f.buy) + " · Sell " + Fmt.exact(f.sell), Theme.MUTED);
		JLabel right = text(Fmt.ago(f.ts, now), Theme.MUTED);
		String tip = "<html>" + ConnectPanel.escape(name) + "<br>Profit each " + Fmt.signedExact(each) + " · total " + Fmt.signedExact(f.profit) + " (after tax)"
			+ "<br>Account: " + ConnectPanel.escape(accounts.label(f.account))
			+ "<br>Click for stats · right-click to delete</html>";
		JPanel card = itemCard3(icons, f.itemId, name, badge, left, right, third, tip);
		javax.swing.JPopupMenu menu = new javax.swing.JPopupMenu();
		javax.swing.JMenuItem del = new javax.swing.JMenuItem("Delete this flip from the list");
		del.addActionListener(e -> flipLog.delete(f));
		menu.add(del);
		card.setComponentPopupMenu(menu);
		for (java.awt.Component c : card.getComponents())
		{
			if (c instanceof javax.swing.JComponent)
			{
				((javax.swing.JComponent) c).setInheritsPopupMenu(true);
			}
		}
		return card;
	}

	/** One buy or sell as an item card, the same look as a flip card: side badge, amount, price each and total, age. */
	static JPanel tradeCard(IconCache icons, int itemId, String name, boolean buy, long qty, long price, long ts, long now)
	{
		return tradeCard(icons, itemId, name, buy, qty, price, ts, now, false);
	}

	/** {@code manual}: a trade you added by hand in Settings, tagged "Manual" so it is never mistaken for a real fill. */
	static JPanel tradeCard(IconCache icons, int itemId, String name, boolean buy, long qty, long price, long ts, long now, boolean manual)
	{
		JLabel badge = text((buy ? "Buy" : "Sell") + (manual ? " · Manual" : ""), buy ? Theme.OK : Theme.BAD);
		JLabel left = text(Fmt.exact(qty) + " x " + Fmt.exact(price), Theme.TEXT);
		JLabel right = text(Fmt.ago(ts, now), Theme.MUTED);
		JLabel third = text("Total " + Fmt.exact(qty * price), Theme.MUTED);
		return itemCard3(icons, itemId, name, badge, left, right, third,
			"<html>" + ConnectPanel.escape(name) + "<br>" + (buy ? "Bought " : "Sold ") + Fmt.exact(qty) + " at " + Fmt.exact(price)
			+ " each<br>Total " + Fmt.exact(qty * price) + "</html>");
	}

	static String hex(Color c)
	{
		return String.format("#%06x", c.getRGB() & 0xffffff);
	}

	static JPanel itemCard(IconCache icons, int itemId, String name, JLabel badge, JLabel left, JLabel right,
		JLabel third, String tooltip, Runnable onClick)
	{
		JPanel card = new Theme.Round(new BorderLayout(4, 0), Theme.PANEL, false, 3);
		card.setBorder(BorderFactory.createEmptyBorder(3, 6, 6, 6));

		JLabel icon = new JLabel();
		icon.setPreferredSize(new Dimension(30, third == null ? 28 : 38));
		icon.setHorizontalAlignment(SwingConstants.CENTER);
		if (icons != null)
		{
			icons.bind(itemId, icon);
		}
		card.add(icon, BorderLayout.WEST);

		JPanel title = new JPanel(new BorderLayout(4, 0));
		title.setOpaque(false);
		JLabel nameLabel = text(name, Theme.TEXT);
		// let long names shrink to fit instead of widening the sidebar
		nameLabel.setMinimumSize(new Dimension(10, 0));
		title.add(nameLabel, BorderLayout.CENTER);
		if (badge != null)
		{
			title.add(badge, BorderLayout.EAST);
		}

		JPanel detail = new JPanel(new BorderLayout(4, 0));
		detail.setOpaque(false);
		detail.add(left, BorderLayout.CENTER);
		detail.add(right, BorderLayout.EAST);

		JPanel lines = new JPanel(new GridLayout(third == null ? 2 : 3, 1, 0, 0));
		lines.setOpaque(false);
		lines.add(title);
		lines.add(detail);
		if (third != null)
		{
			lines.add(third);
		}
		card.add(lines, BorderLayout.CENTER);

		card.setToolTipText(tooltip);
		card.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
		card.addMouseListener(new MouseAdapter()
		{
			@Override
			public void mouseClicked(MouseEvent e)
			{
				// only a plain left click opens the Item tab; right click is for the context menu
				if (!javax.swing.SwingUtilities.isLeftMouseButton(e) || e.isPopupTrigger())
				{
					return;
				}
				onClick.run();
			}

			@Override
			public void mouseEntered(MouseEvent e)
			{
				card.setBackground(Theme.PANEL_2);
			}

			@Override
			public void mouseExited(MouseEvent e)
			{
				card.setBackground(Theme.PANEL);
			}
		});
		card.setMaximumSize(new Dimension(Integer.MAX_VALUE, card.getPreferredSize().height));
		return card;
	}
}
