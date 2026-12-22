package com.ryurex.flipper.ui;

import com.ryurex.flipper.tracking.FlipLog;
import com.ryurex.flipper.tracking.TradeLog;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.GridLayout;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;

/**
 * A separate window with every trade and flip of one account, plus charts: the plugin's own version of the desktop
 * dashboard. Reads only what the plugin stored on this computer.
 */
final class DashboardWindow
{
	private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("dd MMM HH:mm").withZone(ZoneId.systemDefault());
	private static JFrame open;

	private DashboardWindow()
	{
	}

	/** Opens the window, or brings the open one forward after refreshing it. */
	static void show(FlipLog flips, TradeLog trades, String account, String accountLabel)
	{
		Edt.run(() ->
		{
			if (open != null)
			{
				open.dispose();
			}
			open = build(flips, trades, account, accountLabel);
			open.setVisible(true);
			open.toFront();
		});
	}

	private static JFrame build(FlipLog flipLog, TradeLog tradeLog, String account, String accountLabel)
	{
		List<FlipLog.Flip> flips = new ArrayList<>(flipLog.recent(100_000, account));
		List<TradeLog.Trade> trades = tradeLog.all(account, 100_000);

		long profit = 0;
		long volume = 0;
		int wins = 0;
		for (FlipLog.Flip f : flips)
		{
			profit += f.profit;
			volume += f.buy * f.qty;
			if (f.profit > 0)
			{
				wins++;
			}
		}

		JFrame frame = new JFrame("Ryurex dashboard · " + accountLabel);
		frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
		frame.setSize(new Dimension(960, 680));
		frame.setLocationRelativeTo(null);
		JPanel root = new JPanel(new BorderLayout(0, 8));
		Theme.surface(root, Theme.BG);
		root.setBorder(javax.swing.BorderFactory.createEmptyBorder(10, 10, 10, 10));

		JPanel tiles = new JPanel(new GridLayout(1, 5, 8, 0));
		Theme.surface(tiles, Theme.BG);
		tiles.add(tile("Profit", Fmt.signedExact(profit), Cards.profitColor(profit)));
		tiles.add(tile("Flips", Fmt.exact(flips.size()), Theme.TEXT));
		tiles.add(tile("Win rate", flips.isEmpty() ? "-" : Fmt.pct(wins * 100.0 / flips.size()), Theme.TEXT));
		tiles.add(tile("ROI", volume > 0 ? Fmt.pct(profit * 100.0 / volume) : "-", Cards.profitColor(profit)));
		tiles.add(tile("Trades", Fmt.exact(trades.size()), Theme.TEXT));
		root.add(tiles, BorderLayout.NORTH);

		JTabbedPane tabs = new JTabbedPane();
		tabs.setFont(Theme.body());
		JPanel charts = new JPanel(new GridLayout(2, 1, 0, 8));
		Theme.surface(charts, Theme.BG);
		charts.add(cumulativeChart(flips));
		charts.add(itemChart(flips, flipLog));
		tabs.addTab("Charts", charts);
		tabs.addTab("Flips (" + flips.size() + ")", table(flipModel(flips, flipLog)));
		tabs.addTab("Trades (" + trades.size() + ")", table(tradeModel(trades, flipLog)));
		root.add(tabs, BorderLayout.CENTER);
		frame.setContentPane(root);
		return frame;
	}

	private static JPanel tile(String label, String value, Color color)
	{
		JPanel p = new Theme.Round(new BorderLayout(0, 2), Theme.PANEL, true);
		p.setBorder(javax.swing.BorderFactory.createEmptyBorder(8, 10, 8, 10));
		JLabel l = Cards.text(label, Theme.MUTED);
		JLabel v = Cards.text(value, color);
		v.setFont(Theme.title());
		p.add(l, BorderLayout.NORTH);
		p.add(v, BorderLayout.CENTER);
		return p;
	}

	private static JScrollPane table(AbstractTableModel model)
	{
		JTable t = new JTable(model);
		t.setFont(Theme.body());
		t.getTableHeader().setFont(Theme.body());
		t.setBackground(Theme.PANEL);
		t.setForeground(Theme.TEXT);
		t.setGridColor(Theme.BG);
		t.setRowHeight(22);
		t.setAutoCreateRowSorter(false);
		DefaultTableCellRenderer right = new DefaultTableCellRenderer()
		{
			@Override
			public java.awt.Component getTableCellRendererComponent(JTable tb, Object v, boolean sel, boolean foc, int r, int c)
			{
				super.getTableCellRendererComponent(tb, v, sel, foc, r, c);
				setHorizontalAlignment(c >= 2 ? RIGHT : LEFT);
				setBackground(Theme.PANEL);
				String s = String.valueOf(v);
				setForeground(s.startsWith("+") || s.equals("Buy") ? Theme.OK : s.startsWith("-") || s.equals("Sell") ? Theme.BAD : Theme.TEXT);
				return this;
			}
		};
		t.setDefaultRenderer(Object.class, right);
		JScrollPane sp = new JScrollPane(t);
		sp.getViewport().setBackground(Theme.PANEL);
		return sp;
	}

	private static AbstractTableModel flipModel(List<FlipLog.Flip> flips, FlipLog log)
	{
		String[] cols = {"When", "Item", "Amount", "Buy each", "Sell each", "Profit each", "Profit"};
		return new AbstractTableModel()
		{
			public int getRowCount()
			{
				return flips.size();
			}

			public int getColumnCount()
			{
				return cols.length;
			}

			public String getColumnName(int c)
			{
				return cols[c];
			}

			public Object getValueAt(int r, int c)
			{
				FlipLog.Flip f = flips.get(r);
				switch (c)
				{
				case 0:
					return WHEN.format(Instant.ofEpochSecond(f.ts));
				case 1:
					String n = log.name(f.itemId);
					return n == null || n.isEmpty() ? "Item " + f.itemId : n;
				case 2:
					return Fmt.exact(f.qty);
				case 3:
					return Fmt.exact(f.buy);
				case 4:
					return Fmt.exact(f.sell);
				case 5:
					return Fmt.signedExact(f.qty > 0 ? f.profit / f.qty : f.profit);
				default:
					return Fmt.signedExact(f.profit);
				}
			}
		};
	}

	private static AbstractTableModel tradeModel(List<TradeLog.Trade> trades, FlipLog log)
	{
		String[] cols = {"When", "Item", "Side", "Amount", "Price each", "Total"};
		return new AbstractTableModel()
		{
			public int getRowCount()
			{
				return trades.size();
			}

			public int getColumnCount()
			{
				return cols.length;
			}

			public String getColumnName(int c)
			{
				return cols[c];
			}

			public Object getValueAt(int r, int c)
			{
				TradeLog.Trade t = trades.get(r);
				switch (c)
				{
				case 0:
					return WHEN.format(Instant.ofEpochSecond(t.ts));
				case 1:
					String n = log.name(t.itemId);
					return n == null || n.isEmpty() ? "Item " + t.itemId : n;
				case 2:
					return t.buy ? "Buy" : "Sell";
				case 3:
					return Fmt.exact(t.qty);
				case 4:
					return Fmt.exact(t.price);
				default:
					return Fmt.exact(t.price * t.qty);
				}
			}
		};
	}

	/** Running total of profit, flip by flip, oldest to newest. */
	private static JPanel cumulativeChart(List<FlipLog.Flip> flips)
	{
		List<FlipLog.Flip> old = new ArrayList<>(flips);
		Collections.reverse(old);
		double[] ys = new double[old.size()];
		long run = 0;
		for (int i = 0; i < old.size(); i++)
		{
			run += old.get(i).profit;
			ys[i] = run;
		}
		return new ChartPanel("Cumulative profit", ys, null);
	}

	/** Profit of the ten items that made or lost the most. */
	private static JPanel itemChart(List<FlipLog.Flip> flips, FlipLog log)
	{
		Map<Integer, Long> by = new HashMap<>();
		for (FlipLog.Flip f : flips)
		{
			by.merge(f.itemId, f.profit, Long::sum);
		}
		List<Map.Entry<Integer, Long>> top = new ArrayList<>(by.entrySet());
		top.sort((a, b) -> Long.compare(Math.abs(b.getValue()), Math.abs(a.getValue())));
		top = top.subList(0, Math.min(10, top.size()));
		double[] ys = new double[top.size()];
		String[] labels = new String[top.size()];
		for (int i = 0; i < top.size(); i++)
		{
			ys[i] = top.get(i).getValue();
			String n = log.name(top.get(i).getKey());
			labels[i] = n == null || n.isEmpty() ? "#" + top.get(i).getKey() : n;
		}
		return new ChartPanel("Profit by item (top 10)", ys, labels);
	}

	/** Minimal line chart (no labels) or bar chart (with labels), green above zero and red below. */
	private static final class ChartPanel extends JPanel
	{
		private final String title;
		private final double[] ys;
		private final String[] labels;

		ChartPanel(String title, double[] ys, String[] labels)
		{
			this.title = title;
			this.ys = ys;
			this.labels = labels;
			setBackground(Theme.PANEL);
		}

		@Override
		protected void paintComponent(Graphics g0)
		{
			super.paintComponent(g0);
			Graphics2D g = (Graphics2D) g0;
			g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g.setFont(Theme.body());
			FontMetrics fm = g.getFontMetrics();
			g.setColor(Theme.TEXT);
			g.drawString(title, 12, fm.getAscent() + 6);
			if (ys.length == 0)
			{
				g.setColor(Theme.MUTED);
				g.drawString("No flips yet", 12, 50);
				return;
			}
			int left = 70;
			int top = 30;
			int right = getWidth() - 16;
			int bottom = getHeight() - (labels == null ? 16 : 34);
			double min = 0;
			double max = 0;
			for (double y : ys)
			{
				min = Math.min(min, y);
				max = Math.max(max, y);
			}
			if (max == min)
			{
				max = min + 1;
			}
			final double lo = min;
			final double hi = max;
			java.util.function.DoubleUnaryOperator py = v -> bottom - (v - lo) / (hi - lo) * (bottom - top);
			g.setColor(Theme.MUTED);
			g.drawString(Fmt.signedCompact((long) hi), 6, top + fm.getAscent() / 2);
			g.drawString(Fmt.signedCompact((long) lo), 6, bottom);
			int zero = (int) py.applyAsDouble(0);
			g.setColor(new Color(255, 255, 255, 40));
			g.drawLine(left, zero, right, zero);
			if (labels == null)
			{
				int n = ys.length;
				g.setStroke(new BasicStroke(2f));
				for (int i = 1; i < n; i++)
				{
					int x1 = left + (right - left) * (i - 1) / Math.max(1, n - 1);
					int x2 = left + (right - left) * i / Math.max(1, n - 1);
					g.setColor(ys[i] >= 0 ? Theme.OK : Theme.BAD);
					g.drawLine(x1, (int) py.applyAsDouble(ys[i - 1]), x2, (int) py.applyAsDouble(ys[i]));
				}
				return;
			}
			int n = ys.length;
			int slot = (right - left) / n;
			for (int i = 0; i < n; i++)
			{
				int x = left + i * slot + slot / 6;
				int w = slot * 2 / 3;
				int y = (int) py.applyAsDouble(ys[i]);
				g.setColor(ys[i] >= 0 ? Theme.OK : Theme.BAD);
				g.fillRect(x, Math.min(y, zero), w, Math.max(1, Math.abs(zero - y)));
				g.setColor(Theme.MUTED);
				String l = labels[i].length() > 12 ? labels[i].substring(0, 11) + "." : labels[i];
				g.drawString(l, x, getHeight() - 8);
			}
		}
	}
}
