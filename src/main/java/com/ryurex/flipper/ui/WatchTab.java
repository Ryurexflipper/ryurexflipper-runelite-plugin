package com.ryurex.flipper.ui;

import com.ryurex.flipper.api.ApiResult;
import com.ryurex.flipper.api.MarketPage;
import com.ryurex.flipper.api.MarketRow;
import com.ryurex.flipper.api.RyurexApiClient;
import com.ryurex.flipper.tracking.AlertBook;
import com.ryurex.flipper.tracking.Watchlist;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.ScrollPaneConstants;

/** Market watcher: items you saved to check later, with how their price moved since you saved them. */
class WatchTab implements Tab
{
	private final RyurexApiClient api;
	private final IconCache items;
	private final Watchlist watch;
	private final AlertBook alerts;
	private final com.ryurex.flipper.tracking.Favorites favorites;
	private final JPanel root = new JPanel(new BorderLayout(0, Theme.GAP));
	private final JPanel list = new JPanel();
	private final JLabel status = Cards.text(" ", Theme.MUTED);
	private Map<Integer, MarketRow> prices = new HashMap<>();
	private boolean inFlight;
	private long loadedAtMs;

	WatchTab(RyurexApiClient api, IconCache items, Watchlist watch, AlertBook alerts, com.ryurex.flipper.tracking.Favorites favorites)
	{
		this.favorites = favorites;
		this.alerts = alerts;
		alerts.addListener(() -> Edt.run(this::render));
		this.api = api;
		this.items = items;
		this.watch = watch;
		Theme.surface(root, Theme.BG);
		root.add(status, BorderLayout.NORTH);
		list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
		Theme.surface(list, Theme.BG);
		JScrollPane scroll = Theme.scroll(list);
		root.add(scroll, BorderLayout.CENTER);
		watch.addListener(() -> Edt.run(() -> refresh(true)));
		render();
	}

	@Override
	public String title()
	{
		return "Watch";
	}

	@Override
	public JComponent view()
	{
		return root;
	}

	@Override
	public void refresh(boolean force)
	{
		List<Watchlist.Entry> saved = watch.snapshot();
		if (saved.isEmpty())
		{
			render();
			return;
		}
		if (inFlight || (!force && System.currentTimeMillis() - loadedAtMs < 20_000))
		{
			return;
		}
		StringBuilder ids = new StringBuilder();
		for (Watchlist.Entry e : saved)
		{
			ids.append(ids.length() == 0 ? "" : ",").append(e.id);
		}
		Map<String, String> q = new LinkedHashMap<>();
		q.put("ids", ids.toString());
		q.put("limit", "100");
		inFlight = true;
		status.setText("Loading...");
		api.get("api/v1/plugin/market", q, "", MarketPage.class, r -> Edt.run(() -> onResult(r)));
	}

	private void onResult(ApiResult<MarketPage> r)
	{
		inFlight = false;
		if (!r.isOk())
		{
			status.setForeground(Theme.WARN);
			status.setText(r.getMessage().isEmpty() ? "Could not load prices" : r.getMessage());
			return;
		}
		loadedAtMs = System.currentTimeMillis();
		prices = new HashMap<>();
		for (MarketRow row : r.getValue().getRows())
		{
			prices.put(row.getId(), row);
		}
		render();
	}

	private void render()
	{
		list.removeAll();
		List<Watchlist.Entry> saved = watch.snapshot();
		status.setForeground(Theme.MUTED);
		status.setText(Cards.wrap(saved.isEmpty() ? "Items you save to check later (no trades). Right-click an item in Flips, Scan or Picks and choose Watch."
			: saved.size() + " watched · prices only, your trades are in Tracking"));
		for (Watchlist.Entry e : saved)
		{
			list.add(card(e));
		}
		list.revalidate();
		list.repaint();
	}

	private JPanel card(Watchlist.Entry e)
	{
		MarketRow m = prices.get(e.id);
		String name = e.name.isEmpty() ? "Item " + e.id : e.name;
		JLabel badge;
		JLabel left;
		JLabel right;
		String tip;
		if (m == null)
		{
			badge = Cards.text("...", Theme.MUTED);
			left = Cards.text("saved " + Fmt.gp(e.buyAtAdd) + " / " + Fmt.gp(e.sellAtAdd), Theme.MUTED);
			right = Cards.text(" ", Theme.MUTED);
			tip = "<html>" + ConnectPanel.escape(name) + "<br>Loading prices</html>";
		}
		else
		{
			long moved = m.getBuy() - e.buyAtAdd;
			double pct = e.buyAtAdd > 0 ? moved * 100.0 / e.buyAtAdd : 0;
			badge = Cards.text(Fmt.signedGp(m.getMarginNet()), Cards.profitColor(m.getMarginNet()));
			left = Cards.text(Fmt.gp(m.getBuy()) + " / " + Fmt.gp(m.getSell()), Theme.MUTED);
			right = Cards.text(Fmt.pct(pct) + " since saved", pct >= 0 ? Theme.OK : Theme.BAD);
			tip = "<html>" + ConnectPanel.escape(name)
				+ "<br>Now buy " + Fmt.gp(m.getBuy()) + " / sell " + Fmt.gp(m.getSell())
				+ "<br>When saved: buy " + Fmt.gp(e.buyAtAdd) + " / sell " + Fmt.gp(e.sellAtAdd)
				+ "<br>Margin after 2% tax " + Fmt.signedGp(m.getMarginNet()) + " (" + Fmt.pct(m.getRoiNet()) + ")"
				+ "<br>Trend: " + m.getTrend() + "<br>Click for stats · right-click to remove</html>";
		}
		AlertBook.Alert al = alerts.forItem(e.id);
		if (al != null)
		{
			tip = tip.replace("</html>", "<br>Alert: " + al.describe() + (al.fired ? " (fired)" : "") + "</html>");
			left = Cards.text((al.fired ? "! " : "alert ") + Fmt.gp(al.value), al.fired ? Theme.WARN : Theme.ACCENT);
		}
		JPanel card = Cards.itemCard(items, e.id, name, badge, left, right, tip);
		JPopupMenu menu = new JPopupMenu();
		JMenuItem alert = new JMenuItem("Set alert...");
		alert.addActionListener(ev -> askAlert(e, name));
		menu.add(alert);
		if (alerts.forItem(e.id) != null)
		{
			JMenuItem clear = new JMenuItem("Remove alert");
			clear.addActionListener(ev -> alerts.remove(e.id));
			menu.add(clear);
		}
		JMenuItem remove = new JMenuItem("Stop watching " + name);
		remove.addActionListener(ev -> watch.remove(e.id));
		menu.add(remove);
		menu.add(Cards.favoriteItem(menu, favorites, name));
		card.setComponentPopupMenu(menu);
		for (java.awt.Component c : card.getComponents())
		{
			if (c instanceof JComponent)
			{
				((JComponent) c).setInheritsPopupMenu(true);
			}
		}
		return card;
	}

	private void askAlert(Watchlist.Entry e, String name)
	{
		String[] kinds = {"Buy price falls to", "Sell price rises to", "Margin after tax reaches"};
		String[] values = {AlertBook.BUY_BELOW, AlertBook.SELL_ABOVE, AlertBook.MARGIN_ABOVE};
		javax.swing.JComboBox<String> kind = new javax.swing.JComboBox<>(kinds);
		javax.swing.JTextField amount = new javax.swing.JTextField();
		MarketRow m = prices.get(e.id);
		if (m != null)
		{
			amount.setText(String.valueOf(m.getBuy()));
		}
		Object[] form = {name, kind, "Amount (e.g. 1.2m)", amount};
		if (javax.swing.JOptionPane.showConfirmDialog(root, form, "Alert", javax.swing.JOptionPane.OK_CANCEL_OPTION)
			!= javax.swing.JOptionPane.OK_OPTION)
		{
			return;
		}
		Long v = Fmt.parseGp(amount.getText());
		if (v == null || v <= 0)
		{
			status.setForeground(Theme.WARN);
			status.setText("Amount not understood, try 1.2m");
			return;
		}
		alerts.set(e.id, name, values[kind.getSelectedIndex()], v);
	}
}
