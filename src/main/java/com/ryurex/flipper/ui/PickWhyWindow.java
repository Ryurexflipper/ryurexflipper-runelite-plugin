package com.ryurex.flipper.ui;

import com.ryurex.flipper.api.PicksPage;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;

/** A separate window explaining one pick: the numbers behind it, the reasons, and how long each step should take. */
final class PickWhyWindow
{
	private static JFrame open;

	private PickWhyWindow()
	{
	}

	/** Hours to buy, hold and sell. Pure maths so it can be tested; unknown inputs fall back to the 4 hour limit window. */
	static double[] timeline(PicksPage.Pick p)
	{
		double perFourHours = p.getVol24h() > 0 ? p.getVol24h() / 6.0 : 0;
		double buy = perFourHours > 0 && p.getQty() > 0 ? Math.min(4.0, 4.0 * p.getQty() / perFourHours) : 4.0;
		double sell = buy;
		double cycle = p.getTripsPerDay() > 0 ? 24.0 / p.getTripsPerDay() : 12.0;
		double hold = Math.max(0, cycle - buy - sell);
		return new double[]{Math.max(0.1, buy), hold, Math.max(0.1, sell)};
	}

	static String hours(double h)
	{
		if (h < 1)
		{
			return Math.max(1, Math.round(h * 60)) + " min";
		}
		return String.format("%.1f h", h);
	}

	static void show(PicksPage.Pick p)
	{
		if (open != null)
		{
			open.dispose();
		}
		JFrame f = new JFrame("Why: " + p.getName());
		open = f;
		JPanel body = new JPanel();
		body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
		Theme.surface(body, Theme.BG);
		body.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));

		JLabel title = Cards.text(p.getName(), Theme.GOLD);
		title.setFont(Theme.title().deriveFont(16f));
		body.add(row(title));
		body.add(row(Cards.text("Buy " + Fmt.exact(p.getBuy()) + " · Sell " + Fmt.exact(p.getSell()) + " · GE tax " + Fmt.exact(p.getTax()) + " each", Theme.MUTED)));
		body.add(row(Cards.text("Profit " + Fmt.signedExact(p.getMarginNet()) + " each (" + Fmt.pct(p.getRoiNet()) + ") · buy "
			+ Fmt.exact(p.getQty()) + " · about " + Fmt.signedExact(p.getEstDayProfit()) + " a day", Cards.profitColor(p.getMarginNet()))));

		body.add(row(heading("How it was chosen")));
		body.add(row(Cards.text(Cards.wrap("The Stat Engine scores each item on how often the spread stayed positive after tax in recent hourly prices, "
			+ "how many round trips a day it allows and its price pattern. The estimate is margin x quantity x trips x that hit rate; "
			+ "your own earlier profit on the item raises it. It is statistics on past prices, not a promise."), Theme.TEXT)));
		for (String reason : p.getReasons())
		{
			body.add(row(Cards.text(Cards.wrap("• " + reason), Theme.TEXT)));
		}

		double[] t = timeline(p);
		body.add(row(heading("Time span of one round trip")));
		body.add(row(new Timeline(t)));
		body.add(row(Cards.text("Buy about " + hours(t[0]) + " · wait about " + hours(t[1]) + " · sell about " + hours(t[2]), Theme.MUTED)));
		body.add(row(Cards.text(Cards.wrap("Buy and sell times are how long it takes to fill the quantity at the item's trade rate, capped at the "
			+ "4 hour buy limit window. The wait is what is left of the round trip the engine expects."), Theme.MUTED)));

		f.setContentPane(Theme.scroll(body));
		f.setPreferredSize(new Dimension(420, 520));
		f.pack();
		f.setLocationByPlatform(true);
		f.setVisible(true);
	}

	private static JLabel heading(String s)
	{
		JLabel l = Cards.text(s, Theme.GOLD);
		l.setFont(Theme.title());
		l.setBorder(BorderFactory.createEmptyBorder(10, 0, 2, 0));
		return l;
	}

	private static JComponent row(JComponent c)
	{
		c.setAlignmentX(0f);
		return c;
	}

	/** Three coloured bars side by side: buy, wait, sell, as wide as their hours. */
	private static final class Timeline extends JComponent
	{
		private final double[] t;

		Timeline(double[] t)
		{
			this.t = t;
			setPreferredSize(new Dimension(300, 22));
			setMaximumSize(new Dimension(Integer.MAX_VALUE, 22));
		}

		@Override
		protected void paintComponent(Graphics g)
		{
			Graphics2D g2 = (Graphics2D) g.create();
			g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			double total = Math.max(0.01, t[0] + t[1] + t[2]);
			int w = getWidth();
			int x = 0;
			java.awt.Color[] colors = {Theme.OK, Theme.PANEL_2, Theme.BAD};
			for (int i = 0; i < 3; i++)
			{
				int seg = i == 2 ? w - x : (int) Math.round(w * t[i] / total);
				g2.setColor(colors[i]);
				g2.fillRoundRect(x, 2, Math.max(2, seg - 2), 16, 6, 6);
				x += seg;
			}
			g2.dispose();
		}
	}
}
