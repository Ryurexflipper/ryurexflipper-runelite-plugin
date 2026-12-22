package com.ryurex.flipper.ui;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.border.Border;
import net.runelite.client.ui.FontManager;

/** Ryurex web "Dracula" theme tokens (web Navbar palettes), mirrored for Swing. */
public final class Theme
{
	public static final Color BG = new Color(0x282a36);
	public static final Color PANEL = new Color(0x323443);
	public static final Color PANEL_2 = new Color(0x3a3d52);
	public static final Color INPUT = new Color(0x21222c);
	public static final Color TEXT = new Color(0xf8f8f2);
	public static final Color MUTED = new Color(0x9aa5ce);
	public static final Color ACCENT = new Color(0xbd93f9);
	public static final Color CYAN = new Color(0x8be9fd);
	public static final Color PINK = new Color(0xff79c6);
	public static final Color BORDER = new Color(0x44475a);
	public static final Color GOLD = new Color(0xffb86c);
	public static final Color OK = new Color(0x50fa7b);
	public static final Color WARN = new Color(0xf1fa8c);
	public static final Color BAD = new Color(0xff5555);

	public static final int ARC = 10;

	public static final int GAP = 8;

	private Theme()
	{
	}

	public static Font title()
	{
		return FontManager.getRunescapeBoldFont();
	}

	public static Font body()
	{
		return FontManager.getRunescapeSmallFont();
	}

	public static Border card()
	{
		return BorderFactory.createCompoundBorder(new RoundBorder(BORDER, ARC), BorderFactory.createEmptyBorder(GAP, GAP, GAP, GAP));
	}

	public static JButton button(String text, Color bg)
	{
		return new RoundButton(text, bg);
	}

	/** Rounded outline. Corners outside the curve take the parent's colour so inputs look rounded too. */
	public static final class RoundBorder implements Border
	{
		private final Color color;
		private final int arc;

		public RoundBorder(Color color, int arc)
		{
			this.color = color;
			this.arc = arc;
		}

		@Override
		public void paintBorder(java.awt.Component c, Graphics g, int x, int y, int w, int h)
		{
			Graphics2D g2 = (Graphics2D) g.create();
			g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			java.awt.Component parent = c.getParent();
			if (parent != null && c.isOpaque())
			{
				java.awt.geom.Area corners = new java.awt.geom.Area(new java.awt.Rectangle(x, y, w, h));
				corners.subtract(new java.awt.geom.Area(new java.awt.geom.RoundRectangle2D.Float(x, y, w - 1, h - 1, arc, arc)));
				g2.setColor(parent.getBackground());
				g2.fill(corners);
			}
			g2.setColor(color);
			g2.drawRoundRect(x, y, w - 1, h - 1, arc, arc);
			g2.dispose();
		}

		@Override
		public java.awt.Insets getBorderInsets(java.awt.Component c)
		{
			return new java.awt.Insets(1, 1, 1, 1);
		}

		@Override
		public boolean isBorderOpaque()
		{
			return false;
		}
	}

	/** Panel with a rounded filled background; ignores setOpaque so surface() keeps it rounded. */
	public static class Round extends JPanel
	{
		private final boolean outline;
		private final int gap;

		public Round(java.awt.LayoutManager layout, Color fill, boolean outline)
		{
			this(layout, fill, outline, 0);
		}

		/** {@code gap} keeps that many pixels at the bottom unpainted, so stacked rows have space between them. */
		public Round(java.awt.LayoutManager layout, Color fill, boolean outline, int gap)
		{
			super(layout);
			this.gap = gap;
			this.outline = outline;
			super.setOpaque(false);
			setBackground(fill);
		}

		@Override
		public void setOpaque(boolean isOpaque)
		{
			// always see-through so the rounded fill shows
		}

		@Override
		protected void paintComponent(Graphics g)
		{
			Graphics2D g2 = (Graphics2D) g.create();
			g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g2.setColor(getBackground());
			g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1 - gap, ARC, ARC);
			if (outline)
			{
				g2.setColor(BORDER);
				g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1 - gap, ARC, ARC);
			}
			g2.dispose();
		}
	}

	/** Rounded button with a hover tint. */
	public static final class RoundButton extends JButton
	{
		private final Color base;
		private boolean hover;

		RoundButton(String text, Color bg)
		{
			super(text);
			this.base = bg;
			setFocusPainted(false);
			setContentAreaFilled(false);
			setBorderPainted(false);
			super.setOpaque(false);
			setForeground(bg == ACCENT || bg == OK || bg == PINK ? INPUT : TEXT);
			setFont(FontManager.getRunescapeSmallFont());
			setBorder(BorderFactory.createEmptyBorder(5, 10, 5, 10));
			setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
			addMouseListener(new java.awt.event.MouseAdapter()
			{
				@Override
				public void mouseEntered(java.awt.event.MouseEvent e)
				{
					hover = true;
					repaint();
				}

				@Override
				public void mouseExited(java.awt.event.MouseEvent e)
				{
					hover = false;
					repaint();
				}
			});
		}

		@Override
		protected void paintComponent(Graphics g)
		{
			Graphics2D g2 = (Graphics2D) g.create();
			g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			Color fill = !isEnabled() ? BORDER : hover ? base.brighter() : base;
			g2.setColor(fill);
			g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, ARC, ARC);
			g2.dispose();
			super.paintComponent(g);
		}
	}

	/** Rounded tab button: the chosen one is filled and underlined in purple. */
	public static final class RoundToggle extends javax.swing.JToggleButton
	{
		public RoundToggle(String text)
		{
			super(text);
			setFocusPainted(false);
			setContentAreaFilled(false);
			setBorderPainted(false);
			super.setOpaque(false);
			setFont(FontManager.getRunescapeSmallFont());
			setBorder(BorderFactory.createEmptyBorder(4, 2, 4, 2));
			setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
			addItemListener(e -> setForeground(isSelected() ? ACCENT : TEXT));
			setForeground(TEXT);
		}

		@Override
		protected void paintComponent(Graphics g)
		{
			Graphics2D g2 = (Graphics2D) g.create();
			g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g2.setColor(isSelected() ? PANEL_2 : PANEL);
			g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, ARC, ARC);
			if (isSelected())
			{
				g2.setColor(ACCENT);
				g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, ARC, ARC);
			}
			g2.dispose();
			super.paintComponent(g);
		}
	}

	/** A panel that is as wide as its scroll viewport, so nothing is cut off on the right. */
	public static final class FitWidth extends JPanel implements javax.swing.Scrollable
	{
		public FitWidth(java.awt.LayoutManager layout)
		{
			super(layout);
		}

		@Override
		public java.awt.Dimension getPreferredScrollableViewportSize()
		{
			return getPreferredSize();
		}

		@Override
		public int getScrollableUnitIncrement(java.awt.Rectangle r, int o, int d)
		{
			return 16;
		}

		@Override
		public int getScrollableBlockIncrement(java.awt.Rectangle r, int o, int d)
		{
			return 64;
		}

		@Override
		public boolean getScrollableTracksViewportWidth()
		{
			return true;
		}

		@Override
		public boolean getScrollableTracksViewportHeight()
		{
			return false;
		}
	}

	/** Scroll area for a tab body: wraps to the panel width, thin scrollbar, no frame. */
	public static javax.swing.JScrollPane scroll(JComponent content)
	{
		FitWidth wrap = new FitWidth(new java.awt.BorderLayout());
		wrap.setBackground(BG);
		wrap.add(content, java.awt.BorderLayout.NORTH);
		javax.swing.JScrollPane sp = new javax.swing.JScrollPane(wrap);
		sp.setBorder(BorderFactory.createEmptyBorder());
		sp.getViewport().setBackground(BG);
		sp.setHorizontalScrollBarPolicy(javax.swing.ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
		sp.getVerticalScrollBar().setUnitIncrement(16);
		sp.getVerticalScrollBar().setPreferredSize(new java.awt.Dimension(8, 0));
		return sp;
	}

	public static void surface(JComponent c, Color bg)
	{
		c.setBackground(bg);
		c.setOpaque(true);
	}

	/** Sidebar icon drawn in code: accent rounded square with an "R". */
	/** Sidebar icon: the Ryurex R on the Flower of Life (bundled PNG), or a drawn R if the resource is missing. */
	public static BufferedImage navIcon()
	{
		try
		{
			return net.runelite.client.util.ImageUtil.loadImageResource(Theme.class, "/com/ryurex/flipper/icon.png");
		}
		catch (RuntimeException e)
		{
			return drawnNavIcon();
		}
	}

	private static BufferedImage drawnNavIcon()
	{
		BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = img.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		g.setColor(ACCENT);
		g.fillRoundRect(0, 0, 16, 16, 5, 5);
		g.setColor(BG);
		g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 12));
		g.drawString("R", 4, 13);
		g.dispose();
		return img;
	}

	public static Color colorFor(com.ryurex.flipper.auth.AuthState.Phase phase)
	{
		switch (phase)
		{
			case CONNECTED:
				return OK;
			case CONNECTING:
				return ACCENT;
			case OFFLINE:
			case ERROR:
				return WARN;
			case INVALID_KEY:
				return BAD;
			default:
				return MUTED;
		}
	}
}
