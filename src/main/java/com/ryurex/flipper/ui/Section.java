package com.ryurex.flipper.ui;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;

/**
 * A titled block with a small arrow: click the title to fold the content away, click again to open it.
 * Open by default. Each block sits on its own rounded panel so sections are clearly apart.
 */
final class Section extends JPanel
{
	private final JComponent content;
	private final JLabel header;
	private boolean open = true;

	Section(String title, JComponent content)
	{
		super(new BorderLayout(0, 2));
		this.content = content;
		setOpaque(false);
		setBorder(BorderFactory.createEmptyBorder(3, 0, 3, 0));
		Theme.Round box = new Theme.Round(new BorderLayout(0, 2), Theme.PANEL, true);
		box.setBorder(BorderFactory.createEmptyBorder(4, 6, 5, 6));
		header = Cards.text(title, Theme.GOLD);
		header.setIcon(new Arrow());
		header.setIconTextGap(5);
		header.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
		header.setToolTipText("Click to fold or open");
		header.addMouseListener(new MouseAdapter()
		{
			@Override
			public void mouseClicked(MouseEvent e)
			{
				setOpen(!open);
			}
		});
		box.add(header, BorderLayout.NORTH);
		box.add(content, BorderLayout.CENTER);
		add(box, BorderLayout.CENTER);
		setAlignmentX(0f);
	}

	void setOpen(boolean open)
	{
		this.open = open;
		content.setVisible(open);
		header.repaint();
		revalidate();
		repaint();
	}

	void setTitle(String title)
	{
		header.setText(title);
	}

	/** Hidden when there is nothing to show (for example no trades of this item yet). */
	void showIf(boolean any)
	{
		setVisible(any);
	}

	/** Down arrow when open, right arrow when folded. */
	private final class Arrow implements Icon
	{
		@Override
		public void paintIcon(Component c, Graphics g, int x, int y)
		{
			Graphics2D g2 = (Graphics2D) g.create();
			g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g2.setColor(Theme.GOLD);
			g2.setStroke(new BasicStroke(1.6f));
			if (open)
			{
				g2.drawPolyline(new int[]{x + 1, x + 5, x + 9}, new int[]{y + 3, y + 7, y + 3}, 3);
			}
			else
			{
				g2.drawPolyline(new int[]{x + 3, x + 7, x + 3}, new int[]{y + 1, y + 5, y + 9}, 3);
			}
			g2.dispose();
		}

		@Override
		public int getIconWidth()
		{
			return 10;
		}

		@Override
		public int getIconHeight()
		{
			return 10;
		}
	}
}
