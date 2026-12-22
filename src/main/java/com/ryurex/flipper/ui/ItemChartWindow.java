package com.ryurex.flipper.ui;

import com.ryurex.flipper.api.ApiResult;
import com.ryurex.flipper.api.ItemPage;
import com.ryurex.flipper.api.RyurexApiClient;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.swing.ButtonGroup;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JToggleButton;

/**
 * A separate window with one item's price chart, large: pick the timeframe at the top, buy (low) and sell (high)
 * lines with every bar of the range, and the exact prices under the mouse. Same look as the Tracking dashboard
 * window. Uses the same item route as the small chart in the Item tab.
 */
final class ItemChartWindow
{
	/** Every range the item route serves. */
	private static final String[] RANGES = {"1h", "6h", "24h", "7d", "30d"};
	private static JFrame open;

	private ItemChartWindow()
	{
	}

	/** Opens the window for this item (replacing an open one) at the given range. Any thread. */
	static void show(RyurexApiClient api, int itemId, String itemName, String range)
	{
		Edt.run(() ->
		{
			if (open != null)
			{
				open.dispose();
			}
			open = build(api, itemId, itemName, range);
			open.setVisible(true);
			open.toFront();
		});
	}

	private static JFrame build(RyurexApiClient api, int itemId, String itemName, String startRange)
	{
		JFrame frame = new JFrame("Ryurex chart · " + itemName);
		frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
		frame.setSize(new Dimension(1120, 600));
		frame.setLocationRelativeTo(null);
		JPanel root = new JPanel(new BorderLayout(0, 8));
		Theme.surface(root, Theme.BG);
		root.setBorder(javax.swing.BorderFactory.createEmptyBorder(10, 10, 10, 10));

		JLabel lowMin = value();
		JLabel lowAvg = value();
		JLabel highMax = value();
		JLabel highAvg = value();
		JLabel status = Cards.text(" ", Theme.MUTED);
		JPanel tiles = new JPanel(new GridLayout(1, 4, 8, 0));
		Theme.surface(tiles, Theme.BG);
		tiles.add(tile("Lowest buy", lowMin));
		tiles.add(tile("Average buy", lowAvg));
		tiles.add(tile("Highest sell", highMax));
		tiles.add(tile("Average sell", highAvg));

		PriceChart chart = new PriceChart(0, 6, new Dimension(760, 380));
		chart.setShowForecast(true);
		SideStats side = new SideStats();

		JPanel ranges = new JPanel(new GridLayout(1, RANGES.length, 4, 0));
		Theme.surface(ranges, Theme.BG);
		ButtonGroup group = new ButtonGroup();
		Runnable[] loaders = new Runnable[RANGES.length];
		for (int i = 0; i < RANGES.length; i++)
		{
			final String r = RANGES[i];
			JToggleButton b = new Theme.RoundToggle(r);
			loaders[i] = () ->
			{
				status.setForeground(Theme.MUTED);
				status.setText("Loading " + r + "...");
				Map<String, String> q = new LinkedHashMap<>();
				q.put("id", String.valueOf(itemId));
				q.put("range", r);
				api.get("api/v1/plugin/item", q, "", ItemPage.class, res -> Edt.run(() ->
					onPage(frame, res, r, chart, side, status, lowMin, lowAvg, highMax, highAvg)));
			};
			final Runnable load = loaders[i];
			b.addActionListener(e -> load.run());
			group.add(b);
			ranges.add(b);
			if (r.equals(startRange))
			{
				b.setSelected(true);
			}
		}

		JPanel north = new JPanel(new BorderLayout(0, 8));
		Theme.surface(north, Theme.BG);
		north.add(ranges, BorderLayout.NORTH);
		north.add(tiles, BorderLayout.CENTER);
		root.add(north, BorderLayout.NORTH);
		root.add(chart, BorderLayout.CENTER);
		root.add(side.panel, BorderLayout.EAST);
		JLabel legend = Cards.text("<html><span style='color:" + Cards.hex(Theme.OK) + "'>Buy (low)</span> &nbsp; <span style='color:"
			+ Cards.hex(Theme.BAD) + "'>Sell (high)</span> &nbsp; Bars: volume &nbsp; Dashed: estimate from recent prices with its middle half"
			+ " band (not a promise) &nbsp; <span style='color:" + Cards.hex(Theme.ACCENT) + "'>Suggested buy</span></html>", Theme.MUTED);
		JPanel south = new JPanel(new BorderLayout());
		Theme.surface(south, Theme.BG);
		south.add(legend, BorderLayout.WEST);
		south.add(status, BorderLayout.EAST);
		root.add(south, BorderLayout.SOUTH);
		frame.setContentPane(root);

		int start = 2;
		for (int i = 0; i < RANGES.length; i++)
		{
			if (RANGES[i].equals(startRange))
			{
				start = i;
			}
		}
		if (group.getSelection() == null)
		{
			((JToggleButton) ranges.getComponent(start)).setSelected(true);
		}
		loaders[start].run();
		return frame;
	}

	private static void onPage(JFrame frame, ApiResult<ItemPage> r, String range, PriceChart chart, SideStats side, JLabel status,
		JLabel lowMin, JLabel lowAvg, JLabel highMax, JLabel highAvg)
	{
		if (!frame.isDisplayable())
		{
			return;
		}
		if (!r.isOk() || r.getValue() == null)
		{
			status.setForeground(Theme.WARN);
			status.setText(r.getMessage() == null || r.getMessage().isEmpty() ? "Could not load chart" : r.getMessage());
			return;
		}
		ItemPage.Chart c = r.getValue().getChart();
		chart.setVolumes(c.getVol());
		chart.setPoints(c.getPoints());
		side.show(r.getValue(), chart.getForecast());
		lowMin.setText(gp(c.getLow().getMin()));
		lowAvg.setText(gp(c.getLow().getAvg()));
		highMax.setText(gp(c.getHigh().getMax()));
		highAvg.setText(gp(c.getHigh().getAvg()));
		status.setForeground(Theme.MUTED);
		status.setText("Last " + range + " · " + c.getPoints().size() + " bars");
	}

	/** Side column: daily volume, last buy and sell with their time, 24 hour and week change, suggested buy. */
	private static final class SideStats
	{
		final JPanel panel = new JPanel(new GridLayout(0, 1, 0, 6));
		final JLabel daily = value();
		final JLabel lastLow = value();
		final JLabel lastHigh = value();
		final JLabel day = value();
		final JLabel week = value();
		final JLabel buy = value();

		SideStats()
		{
			Theme.surface(panel, Theme.BG);
			panel.setPreferredSize(new Dimension(180, 380));
			panel.add(tile("Daily volume", daily));
			panel.add(tile("Last buy (low)", lastLow));
			panel.add(tile("Last sell (high)", lastHigh));
			panel.add(tile("24 hour change", day));
			panel.add(tile("Week change", week));
			panel.add(tile("Suggested buy", buy));
		}

		void show(ItemPage page, PriceChart.Forecast f)
		{
			ItemPage.Volume v = page.getVolumes() == null ? null : page.getVolumes().get("24h");
			daily.setText(v == null ? "-" : Fmt.exact(v.getBuy() + v.getSell()));
			ItemPage.Stats s = page.getStats() == null ? new ItemPage.Stats() : page.getStats();
			lastLow.setText(trade(s.getLow(), s.getLowTs()));
			lastHigh.setText(trade(s.getHigh(), s.getHighTs()));
			change(day, s.getChange24h());
			change(week, s.getChange7d());
			buy.setText(f == null ? "-" : gp(f.suggestedBuy()));
		}

		private static String trade(long price, long ts)
		{
			if (price <= 0)
			{
				return "-";
			}
			return "<html>" + Fmt.exact(price) + " gp<br><span style='font-size:90%'>" + ago(ts) + "</span></html>";
		}

		private static void change(JLabel l, Double pct)
		{
			if (pct == null)
			{
				l.setText("-");
				l.setForeground(Theme.TEXT);
				return;
			}
			l.setText(String.format("%+.2f%%", pct));
			l.setForeground(pct > 0 ? Theme.OK : pct < 0 ? Theme.BAD : Theme.TEXT);
		}
	}

	/** "42s ago", "5m ago", "3h ago", "2d ago"; "-" when unknown. */
	static String ago(long ts)
	{
		if (ts <= 0)
		{
			return "-";
		}
		long s = Math.max(0, System.currentTimeMillis() / 1000 - ts);
		if (s < 60)
		{
			return s + "s ago";
		}
		if (s < 3600)
		{
			return s / 60 + "m ago";
		}
		if (s < 86400)
		{
			return s / 3600 + "h ago";
		}
		return s / 86400 + "d ago";
	}

	private static String gp(long v)
	{
		return v > 0 ? Fmt.exact(v) + " gp" : "-";
	}

	private static JLabel value()
	{
		JLabel v = Cards.text("-", Theme.TEXT);
		v.setFont(Theme.title());
		return v;
	}

	private static JPanel tile(String label, JLabel value)
	{
		JPanel p = new Theme.Round(new BorderLayout(0, 2), Theme.PANEL, true);
		p.setBorder(javax.swing.BorderFactory.createEmptyBorder(8, 10, 8, 10));
		p.add(Cards.text(label, Theme.MUTED), BorderLayout.NORTH);
		p.add(value, BorderLayout.CENTER);
		return p;
	}
}
