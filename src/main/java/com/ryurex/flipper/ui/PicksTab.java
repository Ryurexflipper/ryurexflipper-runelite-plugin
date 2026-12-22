package com.ryurex.flipper.ui;

import com.ryurex.flipper.RyurexFlipperConfig;
import com.ryurex.flipper.api.ApiResult;
import com.ryurex.flipper.api.PicksPage;
import com.ryurex.flipper.api.RyurexApiClient;
import com.ryurex.flipper.tracking.BlockList;
import com.ryurex.flipper.tracking.Watchlist;
import java.awt.BorderLayout;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;

/** Suggested flips for the gold you set in Settings, ranked from the Stat Engine and checked against live prices. */
class PicksTab implements Tab
{
	private static final DateTimeFormatter HHMM = DateTimeFormatter.ofPattern("HH:mm");

	private final RyurexApiClient api;
	private final IconCache items;
	private final RyurexFlipperConfig config;
	private final Watchlist watch;
	private final BlockList blocked;
	private final com.ryurex.flipper.tracking.Favorites favorites;
	private final JPanel root = new JPanel(new BorderLayout(0, 4));
	private final JPanel list = new JPanel();
	private final JLabel status = Cards.text(" ", Theme.MUTED);
	private boolean inFlight;
	private long loadedAtMs;
	private long loadedCapital = -1;

	PicksTab(RyurexApiClient api, IconCache items, RyurexFlipperConfig config, Watchlist watch, BlockList blocked, com.ryurex.flipper.tracking.Favorites favorites)
	{
		this.blocked = blocked;
		this.favorites = favorites;
		this.api = api;
		this.items = items;
		this.config = config;
		this.watch = watch;
		Theme.surface(root, Theme.BG);

		JButton refresh = Theme.button("Find picks", Theme.ACCENT);
		refresh.setToolTipText("Re-run the suggestions for your capital");
		refresh.addActionListener(e -> refresh(true));
		JPanel top = new JPanel(new BorderLayout(0, 3));
		Theme.surface(top, Theme.BG);
		top.add(refresh, BorderLayout.NORTH);
		JPanel texts = new JPanel();
		texts.setLayout(new BoxLayout(texts, BoxLayout.Y_AXIS));
		texts.setOpaque(false);
		status.setAlignmentX(0f);
		texts.add(status);
		top.add(texts, BorderLayout.CENTER);
		root.add(top, BorderLayout.NORTH);

		list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
		Theme.surface(list, Theme.BG);
		JScrollPane scroll = Theme.scroll(list);
		root.add(scroll, BorderLayout.CENTER);
	}

	@Override
	public String title()
	{
		return "Picks";
	}

	@Override
	public JComponent view()
	{
		return root;
	}

	private long capital()
	{
		Long c = Fmt.parseGp(config.capital());
		return c == null || c <= 0 ? 10_000_000L : c;
	}

	@Override
	public void refresh(boolean force)
	{
		long cap = capital();
		boolean same = cap == loadedCapital;
		if (inFlight || (!force && same && System.currentTimeMillis() - loadedAtMs < 120_000))
		{
			return;
		}
		inFlight = true;
		status.setForeground(Theme.MUTED);
		status.setText(Cards.wrap("Looking for flips for " + Fmt.gp(cap) + " gp..."));
		Map<String, String> q = new LinkedHashMap<>();
		q.put("capital", String.valueOf(cap));
		q.put("limit", "10");
		api.get("api/v1/plugin/picks", q, "", PicksPage.class, r -> Edt.run(() -> onResult(cap, r)));
	}

	private void onResult(long cap, ApiResult<PicksPage> r)
	{
		inFlight = false;
		if (!r.isOk())
		{
			status.setForeground(Theme.WARN);
			status.setText(Cards.wrap(r.getMessage().isEmpty() ? "Could not get picks" : r.getMessage()));
			return;
		}
		loadedAtMs = System.currentTimeMillis();
		loadedCapital = cap;
		PicksPage page = r.getValue();
		list.removeAll();
		for (PicksPage.Pick p : page.getRows())
		{
			if (!blocked.contains(p.getId()))
			{
				list.add(card(p));
			}
		}
		list.revalidate();
		list.repaint();
		boolean set = !config.capital().trim().isEmpty();
		status.setForeground(Theme.MUTED);
		status.setText(Cards.wrap((page.getRows().isEmpty() ? "No good picks right now" : page.getTotal() + " picks")
			+ " for " + Fmt.exact(cap) + " gp" + (set ? "" : " (default; set your capital in Settings)")
			+ " · " + LocalTime.now().format(HHMM)));
		status.setToolTipText(page.getNote() == null || page.getNote().isEmpty() ? null : "<html>" + ConnectPanel.escape(page.getNote()) + "</html>");
	}

	private JPanel card(PicksPage.Pick p)
	{
		JLabel badge = Cards.text("~" + Fmt.signedGp(p.getEstDayProfit()) + "/day", Theme.OK);
		// B and S only: the tax, exact numbers and the reasons for the pick are in the hover text
		JLabel prices = Cards.priceLine(p.getBuy(), p.getSell(), 0);
		JLabel none = new JLabel(" ");
		JLabel third = Cards.text("x" + Fmt.gp(p.getQty()) + " · " + Fmt.signedGp(p.getMarginNet()) + " each · "
			+ Fmt.pct(p.getRoiNet()), Cards.profitColor(p.getMarginNet()));

		StringBuilder why = new StringBuilder("<html><b>" + ConnectPanel.escape(p.getName()) + "</b>"
			+ "<br>Buy (lowest) " + Fmt.exact(p.getBuy()) + " · Sell (highest) " + Fmt.exact(p.getSell())
			+ "<br>GE tax " + Fmt.exact(p.getTax()) + " each · profit " + Fmt.signedExact(p.getMarginNet()) + " each ("
			+ Fmt.pct(p.getRoiNet()) + ")"
			+ "<br>Buy " + Fmt.exact(p.getQty()) + " · about " + Fmt.signedGp(p.getEstDayProfit()) + " gp a day");
		for (String reason : p.getReasons())
		{
			why.append("<br>• ").append(ConnectPanel.escape(reason));
		}
		why.append("<br>Click for stats · right-click for why, block or watch</html>");

		JPanel card = Cards.itemCard3(items, p.getId(), p.getName(), badge, prices, none, third, why.toString());
		JPopupMenu menu = new JPopupMenu();
		JMenuItem block = new JMenuItem("Block " + p.getName());
		block.addActionListener(e ->
		{
			blocked.block(p.getId(), p.getName());
			refresh(true);
		});
		menu.add(block);
		JMenuItem whyItem = new JMenuItem("Why this pick?");
		whyItem.addActionListener(e -> PickWhyWindow.show(p));
		menu.add(whyItem);
		JMenuItem add = new JMenuItem("Watch " + p.getName());
		add.addActionListener(e -> watch.add(p.getId(), p.getName(), p.getBuy(), p.getSell()));
		menu.add(add);
		menu.add(Cards.favoriteItem(menu, favorites, p.getName()));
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
}
