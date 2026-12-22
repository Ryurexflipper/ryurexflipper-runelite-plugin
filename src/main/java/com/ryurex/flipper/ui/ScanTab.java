package com.ryurex.flipper.ui;

import com.ryurex.flipper.api.ApiResult;
import com.ryurex.flipper.api.RyurexApiClient;
import com.ryurex.flipper.api.ScanPage;
import com.ryurex.flipper.tracking.BlockList;
import com.ryurex.flipper.tracking.Watchlist;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.ScrollPaneConstants;

/** Market scanners: dumps, dips, snipe candidates and the biggest movers, compared with 1h and 24h averages. */
class ScanTab implements Tab
{
	private static final DateTimeFormatter HHMM = DateTimeFormatter.ofPattern("HH:mm");
	private static final int PAGE = 15;
	private static final String[] LABELS = {"Dumps (fell in the last hour)", "Dips (under the 24h average)",
		"Snipe candidates (wide gap)", "Market movers"};
	private static final String[] VALUES = {"dumps", "dips", "snipes", "intel"};
	private static final String[] HELP = {
		"Buy price fell 5%+ under the 1h average. Profit assumes it recovers to that average, after tax.",
		"Buy price sits under the 24h average. Slower than a dump, usually bigger.",
		"The buy-sell gap is much wider than this item's last hour. Profit is the current margin after tax.",
		"Items that moved most in the last hour, either way, with real trading volume."};

	private final RyurexApiClient api;
	private final IconCache items;
	private final Watchlist watch;
	private final BlockList blocked;
	private final com.ryurex.flipper.tracking.Favorites favorites;
	private final UiState ui;
	private boolean restoring;
	private final JPanel root = new JPanel(new BorderLayout(0, 4));
	private final JComboBox<String> kind = new JComboBox<>(LABELS);
	private final JTextField minVolume = new JTextField();
	private final JTextField maxBuy = new JTextField();
	private final JTextField minMargin = new JTextField();
	private final JTextField minProfit = new JTextField();
	private final JLabel status = Cards.text(" ", Theme.MUTED);
	private final JLabel help = Cards.text(" ", Theme.MUTED);
	private final JPanel list = new JPanel();
	private final JButton prev = Theme.button("Prev", Theme.PANEL_2);
	private final JButton next = Theme.button("Next", Theme.PANEL_2);
	private final javax.swing.Timer debounce;
	private int offset;
	private int total;
	private boolean inFlight;
	private long loadedAtMs;

	ScanTab(RyurexApiClient api, IconCache items, Watchlist watch, UiState ui, BlockList blocked, com.ryurex.flipper.tracking.Favorites favorites)
	{
		this.blocked = blocked;
		this.favorites = favorites;
		this.ui = ui;
		this.api = api;
		this.items = items;
		this.watch = watch;
		Theme.surface(root, Theme.BG);
		kind.setBackground(Theme.INPUT);
		kind.setForeground(Theme.TEXT);
		kind.setFont(Theme.body());
		DashboardTab.style(minVolume);
		DashboardTab.style(maxBuy);
		DashboardTab.style(minMargin);
		DashboardTab.style(minProfit);
		minMargin.setToolTipText("Minimum profit each after tax");
		minProfit.setToolTipText("Minimum profit each if the price returns to the average");
		minVolume.setToolTipText("Minimum items traded in 24h (default 500)");
		maxBuy.setToolTipText("Highest buy price, e.g. 1m");

		JPanel numbers = new JPanel(new GridLayout(2, 2, 4, 2));
		Theme.surface(numbers, Theme.BG);
		numbers.add(labelled("Min volume (24h)", minVolume));
		numbers.add(labelled("Max buy price", maxBuy));
		numbers.add(labelled("Min margin each", minMargin));
		numbers.add(labelled("Min profit each", minProfit));

		JPanel controls = new JPanel();
		controls.setLayout(new BoxLayout(controls, BoxLayout.Y_AXIS));
		Theme.surface(controls, Theme.BG);
		kind.setAlignmentX(0f);
		numbers.setAlignmentX(0f);
		controls.add(kind);
		controls.add(numbers);
		controls.add(help);
		controls.add(status);
		root.add(controls, BorderLayout.NORTH);

		list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
		Theme.surface(list, Theme.BG);
		JScrollPane scroll = Theme.scroll(list);
		root.add(scroll, BorderLayout.CENTER);

		JPanel pager = new JPanel(new GridLayout(1, 2, 4, 0));
		Theme.surface(pager, Theme.BG);
		pager.add(prev);
		pager.add(next);
		root.add(pager, BorderLayout.SOUTH);

		debounce = new javax.swing.Timer(450, e ->
		{
			saveState();
			offset = 0;
			refresh(true);
		});
		debounce.setRepeats(false);
		javax.swing.event.DocumentListener typed = new javax.swing.event.DocumentListener()
		{
			@Override
			public void insertUpdate(javax.swing.event.DocumentEvent e)
			{
				debounce.restart();
			}

			@Override
			public void removeUpdate(javax.swing.event.DocumentEvent e)
			{
				debounce.restart();
			}

			@Override
			public void changedUpdate(javax.swing.event.DocumentEvent e)
			{
				debounce.restart();
			}
		};
		minVolume.getDocument().addDocumentListener(typed);
		maxBuy.getDocument().addDocumentListener(typed);
		minMargin.getDocument().addDocumentListener(typed);
		minProfit.getDocument().addDocumentListener(typed);
		kind.addActionListener(e ->
		{
			if (restoring)
			{
				return;
			}
			saveState();
			offset = 0;
			refresh(true);
		});
		prev.addActionListener(e ->
		{
			offset = Math.max(0, offset - PAGE);
			refresh(true);
		});
		next.addActionListener(e ->
		{
			if (offset + PAGE < total)
			{
				offset += PAGE;
				refresh(true);
			}
		});
		prev.setEnabled(false);
		next.setEnabled(false);
		ui.whenReady(() -> javax.swing.SwingUtilities.invokeLater(this::restore));
	}

	private void saveState()
	{
		Map<String, String> m = new LinkedHashMap<>();
		m.put("kind", String.valueOf(kind.getSelectedIndex()));
		m.put("minVolume", minVolume.getText());
		m.put("maxBuy", maxBuy.getText());
		m.put("minMargin", minMargin.getText());
		m.put("minProfit", minProfit.getText());
		ui.put("scan", m);
	}

	private void restore()
	{
		Map<String, String> m = ui.get("scan");
		if (m.isEmpty())
		{
			return;
		}
		restoring = true;
		try
		{
			kind.setSelectedIndex(Math.max(0, Math.min(VALUES.length - 1, Integer.parseInt(m.getOrDefault("kind", "0")))));
		}
		catch (NumberFormatException e)
		{
			// keep the default
		}
		minVolume.setText(m.getOrDefault("minVolume", ""));
		maxBuy.setText(m.getOrDefault("maxBuy", ""));
		minMargin.setText(m.getOrDefault("minMargin", ""));
		minProfit.setText(m.getOrDefault("minProfit", ""));
		restoring = false;
		refresh(true);
	}

	private static JComponent labelled(String label, JTextField f)
	{
		JPanel p = new JPanel(new BorderLayout());
		Theme.surface(p, Theme.BG);
		p.add(Cards.text(label, Theme.MUTED), BorderLayout.NORTH);
		p.add(f, BorderLayout.CENTER);
		return p;
	}

	@Override
	public String title()
	{
		return "Scan";
	}

	@Override
	public JComponent view()
	{
		return root;
	}

	private Map<String, String> query()
	{
		Map<String, String> m = new LinkedHashMap<>();
		m.put("kind", VALUES[kind.getSelectedIndex()]);
		Long v = Fmt.parseGp(minVolume.getText());
		if (v != null && v >= 0 && !minVolume.getText().trim().isEmpty())
		{
			m.put("min_volume", String.valueOf(v));
		}
		Long b = Fmt.parseGp(maxBuy.getText());
		if (b != null && b > 0)
		{
			m.put("max_buy", String.valueOf(b));
		}
		Long mm = Fmt.parseGp(minMargin.getText());
		if (mm != null && mm > 0)
		{
			m.put("min_margin", String.valueOf(mm));
		}
		Long mp = Fmt.parseGp(minProfit.getText());
		if (mp != null && mp > 0)
		{
			m.put("min_profit", String.valueOf(mp));
		}
		m.put("offset", String.valueOf(offset));
		m.put("limit", String.valueOf(PAGE));
		return m;
	}

	@Override
	public void refresh(boolean force)
	{
		if (inFlight || (!force && System.currentTimeMillis() - loadedAtMs < 30_000))
		{
			return;
		}
		Map<String, String> q = query();
		final String key = q.toString();
		inFlight = true;
		help.setText("<html>" + HELP[kind.getSelectedIndex()] + "</html>");
		status.setText("Scanning...");
		api.get("api/v1/plugin/scan", q, "", ScanPage.class, r -> Edt.run(() -> onResult(key, r)));
	}

	private void onResult(String sentKey, ApiResult<ScanPage> r)
	{
		inFlight = false;
		if (!sentKey.equals(query().toString()))
		{
			refresh(true);
			return;
		}
		if (!r.isOk())
		{
			status.setForeground(Theme.WARN);
			status.setText(r.getMessage().isEmpty() ? "Could not scan" : r.getMessage());
			return;
		}
		loadedAtMs = System.currentTimeMillis();
		ScanPage page = r.getValue();
		total = page.getTotal();
		list.removeAll();
		for (ScanPage.Row row : page.getRows())
		{
			if (!blocked.contains(row.getId()))
			{
				list.add(card(row));
			}
		}
		list.revalidate();
		list.repaint();
		status.setForeground(Theme.MUTED);
		status.setText(total == 0 ? "Nothing found right now · " + page.getSummary()
			: (offset + 1) + "-" + Math.min(offset + PAGE, total) + " of " + total + " · "
			+ LocalTime.now().format(HHMM) + " · " + page.getSummary());
		prev.setEnabled(offset > 0);
		next.setEnabled(offset + PAGE < total);
	}

	private JPanel card(ScanPage.Row r)
	{
		boolean intel = "intel".equals(VALUES[kind.getSelectedIndex()]);
		JLabel badge = Cards.text(Fmt.pct(r.getChangePct()), r.getChangePct() >= 0 ? Theme.OK : Theme.BAD);
		JLabel prices = Cards.priceLine(r.getBuy(), r.getSell(), 0);   // tax is in the tooltip: keeps the exact prices on one readable line
		JLabel none = new JLabel(" ");
		JLabel third = Cards.text("Profit " + Fmt.signedGp(r.getMarginNet()) + " each · " + Fmt.pct(r.getRoiNet()),
			Cards.profitColor(r.getMarginNet()));
		String tip = "<html>" + ConnectPanel.escape(r.getName())
			+ "<br>" + ConnectPanel.escape(r.getNote())
			+ "<br><b>B</b> lowest buy " + Fmt.exact(r.getBuy()) + " · <b>S</b> highest sell " + Fmt.exact(r.getSell())
			+ "<br>GE tax on the sale " + Fmt.exact(r.getTax()) + " each · margin after tax " + Fmt.signedExact(r.getMarginNet())
			+ " (" + Fmt.pct(r.getRoiNet()) + ")"
			+ "<br>Average it is compared with: " + Fmt.gp(r.getRef())
			+ (intel ? "" : "<br>Profit each if it recovers to that average: " + Fmt.signedExact(r.getEstProfit()) + " (after 2% tax)")
			+ "<br>Traded " + Fmt.gp(r.getVolume()) + " in 24h · limit " + Fmt.gp(r.getLimit())
			+ "<br>Click for stats · right-click to block or watch</html>";
		JPanel card = Cards.itemCard3(items, r.getId(), r.getName(), badge, prices, none, third, tip);
		JPopupMenu menu = new JPopupMenu();
		JMenuItem block = new JMenuItem("Block " + r.getName());
		block.addActionListener(e ->
		{
			blocked.block(r.getId(), r.getName());
			refresh(true);
		});
		menu.add(block);
		JMenuItem add = new JMenuItem("Watch " + r.getName());
		add.addActionListener(e -> watch.add(r.getId(), r.getName(), r.getBuy(), r.getSell()));
		menu.add(add);
		menu.add(Cards.favoriteItem(menu, favorites, r.getName()));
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
