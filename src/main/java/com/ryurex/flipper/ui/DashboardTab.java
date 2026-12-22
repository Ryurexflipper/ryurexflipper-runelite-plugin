package com.ryurex.flipper.ui;

import com.ryurex.flipper.RyurexFlipperConfig;
import com.ryurex.flipper.api.ApiResult;
import com.ryurex.flipper.api.MarketPage;
import com.ryurex.flipper.api.MarketRow;
import com.ryurex.flipper.api.RyurexApiClient;
import com.ryurex.flipper.tracking.AccountBook;
import com.ryurex.flipper.tracking.BlockList;
import com.ryurex.flipper.tracking.BuyLimits;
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
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.ScrollPaneConstants;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/**
 * Flip suggestions: the website dashboard in sidebar form. A preset fills in the filters below it; changing any
 * filter switches the preset to "Custom". The time window ranks items by their average prices and volume over
 * the last 5 minutes, 1, 6 or 24 hours instead of the live price.
 */
class DashboardTab implements Tab
{
	private static final String PATH = "api/v1/plugin/market";
	private static final DateTimeFormatter HHMM = DateTimeFormatter.ofPattern("HH:mm");

	private static final String[] WINDOW_LABELS = {"Now", "Last 5m", "Last 1h", "Last 6h", "Last 24h"};
	private static final String[] WINDOW_VALUES = {"latest", "5m", "1h", "6h", "24h"};
	private static final String[] SORT_LABELS = {"Best score", "Biggest margin", "Best ROI", "Most volume",
		"Profit per limit", "Profit per 4h", "Lowest buy", "Fit my capital"};
	private static final String[] SORT_VALUES = {"score", "margin", "roi", "volume", "potential", "exp4h", "buy_low", "capital"};
	private static final String[] MEMBERS_LABELS = {"All items", "Free-to-play", "Members"};
	private static final String[] MEMBERS_VALUES = {"all", "f2p", "p2p"};
	private static final String[] TREND_LABELS = {"Any trend", "Rising", "Falling", "Flat"};
	private static final String[] TREND_VALUES = {"all", "bull", "bear", "side"};
	private static final String[] GRADE_LABELS = {"Any grade", "S only", "A or better", "B or better", "C or better"};
	private static final String[] GRADE_VALUES = {"", "S", "S,A", "S,A,B", "S,A,B,C"};
	private static final String CUSTOM = "Custom";

	/** Preset name -> control values (anything not listed goes back to its default). */
	private static final Map<String, Map<String, String>> PRESETS = new LinkedHashMap<>();

	static
	{
		PRESETS.put("Best overall", p("minMargin", "1"));
		PRESETS.put("Biggest margin", p("sort", "1", "minMargin", "1", "minVol", "1000"));
		PRESETS.put("Best ROI", p("sort", "2", "minMargin", "1", "minVol", "5000"));
		PRESETS.put("High volume", p("sort", "3", "minMargin", "1", "minVol", "100000"));
		PRESETS.put("Max profit per limit", p("sort", "4", "minMargin", "1"));
		PRESETS.put("Under 1M buy", p("minMargin", "1", "maxBuy", "1m"));
		PRESETS.put("Free-to-play", p("members", "1", "minMargin", "1"));
		PRESETS.put("Best over 1h", p("window", "2", "sort", "4", "minMargin", "1", "minVol", "100"));
		PRESETS.put("Best over 6h", p("window", "3", "sort", "4", "minMargin", "1", "minVol", "500"));
		PRESETS.put("Best over 24h", p("window", "4", "sort", "4", "minMargin", "1", "minVol", "1000"));
		PRESETS.put("Quick flips (5m)", p("window", "1", "sort", "4", "minMargin", "1", "minVol", "20"));
		PRESETS.put("Rising and liquid", p("trend", "1", "minMargin", "1", "minVol", "5000"));
		PRESETS.put("My favourites", p("favorites", "1", "sort", "1"));
		PRESETS.put("All items", p());
	}

	private final RyurexApiClient api;
	private final IconCache items;
	private final RyurexFlipperConfig config;
	private final Watchlist watch;
	private final UiState ui;
	private final BuyLimits limits;
	private final AccountBook accounts;
	private final BlockList blocked;
	private final JPanel root = new JPanel(new BorderLayout(0, 4));

	private final JTextField search = field("Search items");
	private final JComboBox<String> preset = combo(names());
	private final JComboBox<String> window = combo(WINDOW_LABELS);
	private final JComboBox<String> sort = combo(SORT_LABELS);
	private final JComboBox<String> members = combo(MEMBERS_LABELS);
	private final JComboBox<String> trend = combo(TREND_LABELS);
	private final JComboBox<String> grade = combo(GRADE_LABELS);
	private final JTextField minBuy = field("Lowest buy price (e.g. 5k, 1.5m)");
	private final JTextField maxBuy = field("Highest buy price (e.g. 5k, 1.5m)");
	private final JTextField minVol = field("Minimum items traded in the chosen window");
	private final JTextField minMargin = field("Minimum profit each after tax");
	private final JTextField minRoi = field("Minimum return after tax, in percent");
	private final JTextField minProfit = field("Minimum profit for a full buy limit");

	private final com.ryurex.flipper.tracking.Favorites favorites;
	private final JCheckBox favoritesOnly = check("Favourites only", "Only your favourites (the Lists tab and Item star list, same as the website)");
	private final JCheckBox hideBlocked = check("Hide blocklist", "Hide items on your website blocklist");
	private final JPanel more = new JPanel(new GridLayout(0, 2, 4, 2));
	private final JButton moreToggle = Theme.button("More filters", Theme.PANEL_2);
	private final JButton reset = Theme.button("Reset", Theme.PANEL_2);
	private final JPanel list = new JPanel();
	private final JLabel status = Cards.text(" ", Theme.MUTED);
	private final JButton prev = Theme.button("Prev", Theme.PANEL_2);
	private final JButton next = Theme.button("Next", Theme.PANEL_2);
	private final Timer debounce;

	private boolean applying;
	private int offset;
	private int total;
	private String etag = "";
	private String lastQueryKey = "";
	private boolean inFlight;
	private long loadedAtMs;

	DashboardTab(RyurexApiClient api, IconCache items, RyurexFlipperConfig config, BlockList blocked, Watchlist watch, UiState ui, BuyLimits limits, AccountBook accounts,
		com.ryurex.flipper.tracking.Favorites favorites)
	{
		this.favorites = favorites;
		favorites.addListener(() -> Edt.run(() ->
		{
			if (favoritesOnly.isSelected())
			{
				refresh(true);
			}
		}));
		this.limits = limits;
		this.accounts = accounts;
		limits.addListener(() -> Edt.run(() -> refresh(true)));
		this.ui = ui;
		this.watch = watch;
		this.api = api;
		this.items = items;
		this.config = config;
		this.blocked = blocked;
		Theme.surface(root, Theme.BG);

		JPanel controls = new JPanel();
		controls.setLayout(new BoxLayout(controls, BoxLayout.Y_AXIS));
		Theme.surface(controls, Theme.BG);
		controls.add(spaced(search));
		controls.add(spaced(preset));
		JPanel pair = new JPanel(new GridLayout(1, 2, 4, 0));
		Theme.surface(pair, Theme.BG);
		pair.add(window);
		sort.setToolTipText("Profit per 4h = profit each x what you can realistically fill in one buy window (10% of trades, capped by the buy limit)");
		pair.add(sort);
		controls.add(spaced(pair));

		Theme.surface(more, Theme.BG);
		more.add(members);
		more.add(trend);
		more.add(grade);
		more.add(new JLabel());
		more.add(favoritesOnly);
		more.add(hideBlocked);
		more.add(labelled("Min buy", minBuy));
		more.add(labelled("Max buy", maxBuy));
		more.add(labelled("Min volume", minVol));
		more.add(labelled("Min margin", minMargin));
		more.add(labelled("Min ROI %", minRoi));
		more.add(labelled("Min profit/limit", minProfit));
		more.setVisible(false);
		more.setAlignmentX(0f);

		JPanel actions = new JPanel(new GridLayout(1, 2, 4, 0));
		Theme.surface(actions, Theme.BG);
		actions.add(moreToggle);
		actions.add(reset);
		controls.add(spaced(actions));
		controls.add(more);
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

		ui.whenReady(() -> javax.swing.SwingUtilities.invokeLater(this::restore));
		debounce = new Timer(450, e -> resetAndLoad());
		debounce.setRepeats(false);
		DocumentListener typed = new DocumentListener()
		{
			@Override
			public void insertUpdate(DocumentEvent e)
			{
				changedByUser(e);
			}

			@Override
			public void removeUpdate(DocumentEvent e)
			{
				changedByUser(e);
			}

			@Override
			public void changedUpdate(DocumentEvent e)
			{
				changedByUser(e);
			}
		};
		search.getDocument().addDocumentListener(new DocumentListener()
		{
			// searching does not make the preset "Custom"
			@Override
			public void insertUpdate(DocumentEvent e)
			{
				debounce.restart();
			}

			@Override
			public void removeUpdate(DocumentEvent e)
			{
				debounce.restart();
			}

			@Override
			public void changedUpdate(DocumentEvent e)
			{
				debounce.restart();
			}
		});
		for (JTextField f : new JTextField[]{minBuy, maxBuy, minVol, minMargin, minRoi, minProfit})
		{
			f.getDocument().addDocumentListener(typed);
		}
		favoritesOnly.addActionListener(e -> changedByUser(null));
		hideBlocked.addActionListener(e -> changedByUser(null));
		for (JComboBox<String> c : java.util.Arrays.asList(window, sort, members, trend, grade))
		{
			c.addActionListener(e -> changedByUser(null));
		}
		preset.addActionListener(e ->
		{
			if (!applying && !CUSTOM.equals(preset.getSelectedItem()))
			{
				applyPreset((String) preset.getSelectedItem());
				resetAndLoad();
			}
		});
		moreToggle.addActionListener(e ->
		{
			more.setVisible(!more.isVisible());
			moreToggle.setText(more.isVisible() ? "Fewer filters" : "More filters");
			root.revalidate();
		});
		reset.addActionListener(e ->
		{
			search.setText("");
			preset.setSelectedItem("Best overall");
		});
		prev.addActionListener(e ->
		{
			offset = Math.max(0, offset - pageSize());
			refresh(true);
		});
		next.addActionListener(e ->
		{
			if (offset + pageSize() < total)
			{
				offset += pageSize();
				refresh(true);
			}
		});
		applyPreset("Best overall");
		updatePager();
	}

	// ---- controls ----

	private static String[] names()
	{
		String[] n = PRESETS.keySet().toArray(new String[PRESETS.size() + 1]);
		n[n.length - 1] = CUSTOM;
		return n;
	}

	private static Map<String, String> p(String... kv)
	{
		Map<String, String> m = new LinkedHashMap<>();
		for (int i = 0; i + 1 < kv.length; i += 2)
		{
			m.put(kv[i], kv[i + 1]);
		}
		return m;
	}

	private static JCheckBox check(String text, String tip)
	{
		JCheckBox c = new JCheckBox(text);
		c.setFont(Theme.body());
		c.setForeground(Theme.TEXT);
		c.setOpaque(false);
		c.setToolTipText(tip);
		return c;
	}

	private static JComboBox<String> combo(String[] values)
	{
		JComboBox<String> c = new JComboBox<>(values);
		// A combo asks for the width of its widest entry; two side by side would push the 225 px panel wider
		// than the sidebar. Size it for a typical entry instead and let the renderer trim longer ones.
		c.setPrototypeDisplayValue("Profit per limit");
		c.setMinimumSize(new java.awt.Dimension(40, 0));
		c.setBackground(Theme.INPUT);
		c.setForeground(Theme.TEXT);
		c.setFont(Theme.body());
		c.setMaximumRowCount(14);
		return c;
	}

	private static JTextField field(String tip)
	{
		JTextField f = new JTextField();
		style(f);
		f.setToolTipText(tip);
		return f;
	}

	static void style(JTextField f)
	{
		f.setBackground(Theme.INPUT);
		f.setForeground(Theme.TEXT);
		f.setCaretColor(Theme.TEXT);
		f.setFont(Theme.body());
		f.setBorder(BorderFactory.createCompoundBorder(
			new Theme.RoundBorder(Theme.BORDER, Theme.ARC), BorderFactory.createEmptyBorder(2, 6, 2, 6)));
	}

	private static JComponent spaced(JComponent c)
	{
		JPanel p = new JPanel(new BorderLayout());
		Theme.surface(p, Theme.BG);
		p.setBorder(BorderFactory.createEmptyBorder(0, 0, 3, 0));
		p.add(c, BorderLayout.CENTER);
		p.setAlignmentX(0f);
		return p;
	}

	private static JComponent labelled(String label, JTextField f)
	{
		JPanel p = new JPanel(new BorderLayout(0, 0));
		Theme.surface(p, Theme.BG);
		JLabel l = Cards.text(label, Theme.MUTED);
		p.add(l, BorderLayout.NORTH);
		p.add(f, BorderLayout.CENTER);
		return p;
	}

	private void changedByUser(Object ignored)
	{
		if (applying)
		{
			return;
		}
		applying = true;
		preset.setSelectedItem(CUSTOM);
		applying = false;
		debounce.restart();
	}

	private void applyPreset(String name)
	{
		Map<String, String> v = PRESETS.get(name);
		if (v == null)
		{
			return;
		}
		applying = true;
		try
		{
			preset.setSelectedItem(name);
			window.setSelectedIndex(index(v, "window"));
			sort.setSelectedIndex(index(v, "sort"));
			members.setSelectedIndex(index(v, "members"));
			trend.setSelectedIndex(index(v, "trend"));
			grade.setSelectedIndex(index(v, "grade"));
			minBuy.setText(v.getOrDefault("minBuy", ""));
			maxBuy.setText(v.getOrDefault("maxBuy", ""));
			minVol.setText(v.getOrDefault("minVol", ""));
			minMargin.setText(v.getOrDefault("minMargin", ""));
			minRoi.setText(v.getOrDefault("minRoi", ""));
			minProfit.setText(v.getOrDefault("minProfit", ""));
			favoritesOnly.setSelected("1".equals(v.get("favorites")));
			hideBlocked.setSelected("1".equals(v.get("hideBlocked")));
		}
		finally
		{
			applying = false;
		}
	}

	private static int index(Map<String, String> v, String key)
	{
		return Integer.parseInt(v.getOrDefault(key, "0"));
	}

	private int pageSize()
	{
		return Math.max(5, Math.min(40, config.rowsPerPage()));
	}

	// ---- Tab ----

	@Override
	public String title()
	{
		return "Flips";
	}

	@Override
	public JComponent view()
	{
		return root;
	}

	private Map<String, String> snapshot()
	{
		Map<String, String> m = new LinkedHashMap<>();
		m.put("preset", String.valueOf(preset.getSelectedItem()));
		m.put("window", String.valueOf(window.getSelectedIndex()));
		m.put("sort", String.valueOf(sort.getSelectedIndex()));
		m.put("members", String.valueOf(members.getSelectedIndex()));
		m.put("trend", String.valueOf(trend.getSelectedIndex()));
		m.put("grade", String.valueOf(grade.getSelectedIndex()));
		m.put("minBuy", minBuy.getText());
		m.put("maxBuy", maxBuy.getText());
		m.put("minVol", minVol.getText());
		m.put("minMargin", minMargin.getText());
		m.put("minRoi", minRoi.getText());
		m.put("minProfit", minProfit.getText());
		m.put("favorites", String.valueOf(favoritesOnly.isSelected()));
		m.put("hideBlocked", String.valueOf(hideBlocked.isSelected()));
		return m;
	}

	private static void pick(JComboBox<String> box, String v)
	{
		try
		{
			int i = Integer.parseInt(v);
			if (i >= 0 && i < box.getItemCount())
			{
				box.setSelectedIndex(i);
			}
		}
		catch (NumberFormatException e)
		{
			// keep the default
		}
	}

	/** Put the saved filters back, then load the list. */
	private void restore()
	{
		Map<String, String> m = ui.get("flips");
		if (m.isEmpty())
		{
			return;
		}
		applying = true;
		try
		{
			pick(window, m.get("window"));
			pick(sort, m.get("sort"));
			pick(members, m.get("members"));
			pick(trend, m.get("trend"));
			pick(grade, m.get("grade"));
			minBuy.setText(m.getOrDefault("minBuy", ""));
			maxBuy.setText(m.getOrDefault("maxBuy", ""));
			minVol.setText(m.getOrDefault("minVol", ""));
			minMargin.setText(m.getOrDefault("minMargin", ""));
			minRoi.setText(m.getOrDefault("minRoi", ""));
			minProfit.setText(m.getOrDefault("minProfit", ""));
			favoritesOnly.setSelected(Boolean.parseBoolean(m.get("favorites")));
			hideBlocked.setSelected(Boolean.parseBoolean(m.get("hideBlocked")));
			String p = m.get("preset");
			if (p != null)
			{
				preset.setSelectedItem(p);
			}
		}
		finally
		{
			applying = false;
		}
		offset = 0;
		refresh(true);
	}

	private void resetAndLoad()
	{
		ui.put("flips", snapshot());
		offset = 0;
		refresh(true);
	}

	/** Query for the current controls. Blank or unreadable boxes send nothing. */
	private Map<String, String> query()
	{
		Map<String, String> m = new LinkedHashMap<>();
		m.put("q", search.getText().trim());
		m.put("window", WINDOW_VALUES[window.getSelectedIndex()]);
		m.put("sort", SORT_VALUES[sort.getSelectedIndex()]);
		m.put("members", MEMBERS_VALUES[members.getSelectedIndex()]);
		m.put("trend", TREND_VALUES[trend.getSelectedIndex()]);
		m.put("grade", GRADE_VALUES[grade.getSelectedIndex()]);
		Long cap = Fmt.parseGp(config.capital());
		if (cap != null && cap > 0)
		{
			m.put("capital", String.valueOf(cap));
		}
		String ex = blocked.idsCsv();
		if (!ex.isEmpty())
		{
			m.put("exclude", ex);
		}
		if (favoritesOnly.isSelected())
		{
			// the plugin's own favourites list (same one the Lists tab and item star use), so a star shows here
			// at once, before it reaches the account; "0" matches nothing when none are starred
			java.util.List<Integer> fav = favorites.ids(500);
			StringBuilder ids = new StringBuilder();
			for (Integer id : fav)
			{
				ids.append(ids.length() > 0 ? "," : "").append(id);
			}
			m.put("ids", ids.length() == 0 ? "0" : ids.toString());
		}
		if (hideBlocked.isSelected())
		{
			m.put("hide_blocked", "true");
		}
		put(m, "min_buy", Fmt.parseGp(minBuy.getText()));
		put(m, "max_buy", Fmt.parseGp(maxBuy.getText()));
		put(m, "min_volume", Fmt.parseGp(minVol.getText()));
		put(m, "min_margin", Fmt.parseGp(minMargin.getText()));
		put(m, "min_potential", Fmt.parseGp(minProfit.getText()));
		try
		{
			String roi = minRoi.getText().trim();
			if (!roi.isEmpty())
			{
				m.put("min_roi", String.valueOf(Double.parseDouble(roi)));
			}
		}
		catch (NumberFormatException e)
		{
			// ignore a half-typed number
		}
		m.put("offset", String.valueOf(offset));
		m.put("limit", String.valueOf(pageSize()));
		return m;
	}

	private static void put(Map<String, String> m, String key, Long v)
	{
		if (v != null && (v > 0 || "min_margin".equals(key)))
		{
			m.put(key, String.valueOf(v));
		}
	}

	@Override
	public void refresh(boolean force)
	{
		if (inFlight || (!force && System.currentTimeMillis() - loadedAtMs < 20_000))
		{
			return;
		}
		Map<String, String> query = query();
		String key = query.toString();
		if (!key.equals(lastQueryKey))
		{
			etag = "";
		}
		final String sentKey = key;
		inFlight = true;
		status.setText("Loading...");
		api.get(PATH, query, etag, MarketPage.class, r -> Edt.run(() -> onResult(sentKey, r)));
	}

	private void onResult(String sentKey, ApiResult<MarketPage> r)
	{
		inFlight = false;
		if (!sentKey.equals(query().toString()))
		{
			refresh(true); // the user changed filters while this was loading
			return;
		}
		switch (r.getStatus())
		{
			case OK:
				lastQueryKey = sentKey;
				etag = r.getEtag();
				loadedAtMs = System.currentTimeMillis();
				render(r.getValue());
				break;
			case NOT_MODIFIED:
				loadedAtMs = System.currentTimeMillis();
				status.setText(summary() + " · " + LocalTime.now().format(HHMM));
				break;
			default:
				status.setForeground(Theme.WARN);
				status.setText(r.getMessage().isEmpty() ? "Could not load prices" : r.getMessage());
				return;
		}
		status.setForeground(Theme.MUTED);
	}

	private String summary()
	{
		if (total == 0)
		{
			return "No items match";
		}
		String w = window.getSelectedIndex() == 0 ? "" : " (" + WINDOW_LABELS[window.getSelectedIndex()] + " avg)";
		return (offset + 1) + "-" + Math.min(offset + pageSize(), total) + " of " + total + w;
	}

	private void render(MarketPage page)
	{
		total = page.getTotal();
		list.removeAll();
		for (MarketRow row : page.getRows())
		{
			list.add(card(row));
		}
		list.revalidate();
		list.repaint();
		status.setText(summary() + " · " + LocalTime.now().format(HHMM));
		updatePager();
	}

	/** Minutes since the newest trade the prices come from; 0 when unknown. */
	private static long staleMinutes(MarketRow r)
	{
		return r.getUpdated() <= 0 ? 0 : Math.max(0, (System.currentTimeMillis() / 1000 - r.getUpdated()) / 60);
	}

	private JPanel card(MarketRow r)
	{
		boolean now = window.getSelectedIndex() == 0;
		long tax = Math.max(0, r.getMargin() - r.getMarginNet());
		JLabel grade = Cards.text(r.getGrade(), Cards.gradeColor(r.getGrade()));
		JLabel prices = Cards.priceLine(r.getBuy(), r.getSell(), tax);
		JLabel none = new JLabel(" ");
		limits.learn(r.getId(), r.getName());
		String used = limits.describe(accounts.current(), r.getId(), r.getLimit());
		boolean fit = r.getCapitalQty() > 0;
		String warn = now && staleMinutes(r) >= 60 ? " · old quote" : now && r.isStale() ? " · old quote" : "";
		JLabel profit = Cards.text("Profit " + Fmt.signedGp(r.getMarginNet()) + " each · " + Fmt.pct(r.getRoiNet())
			+ (r.isThin() ? " · thin" : "") + warn, Cards.profitColor(r.getMarginNet()));
		String tip = "<html><b>" + ConnectPanel.escape(r.getName()) + "</b>"
			+ "<br>Buy " + Fmt.exact(r.getBuy()) + " · Sell " + Fmt.exact(r.getSell())
			+ (now ? "" : " (" + WINDOW_LABELS[window.getSelectedIndex()] + " average)")
			+ "<br>Tax " + Fmt.exact(tax) + " each" + (tax == 0 ? " (none)" : "")
			+ "<br>Profit each " + Fmt.signedExact(r.getMarginNet()) + " (" + Fmt.pct(r.getRoiNet()) + ")"
			+ "<br>Traded " + Fmt.exact(r.getVolume()) + (now ? " in 24h" : " in window") + " · limit " + Fmt.exact(r.getLimit())
			+ "<br>Likely profit in 4h: " + Fmt.signedExact(r.getExp4h())
			+ (fit ? "<br>With your cash: " + Fmt.exact(r.getCapitalQty()) + " items, " + Fmt.signedExact(r.getCapitalProfit()) : "")
			+ (r.isThin() ? "<br>Thin market: offers may fill slowly" : "")
			+ (used.isEmpty() ? "" : "<br>Your limit: " + ConnectPanel.escape(used))
			+ (now && staleMinutes(r) >= 60 ? "<br>Newest trade is " + staleMinutes(r) / 60 + "h old" : "")
			+ "<br>Click for stats · right-click to block or watch</html>";
		JPanel card = Cards.itemCard3(items, r.getId(), r.getName(), grade, prices, none, profit, tip);
		JPopupMenu menu = new JPopupMenu();
		JMenuItem block = new JMenuItem("Block " + r.getName());
		block.addActionListener(e ->
		{
			blocked.block(r.getId(), r.getName());
			refresh(true);
		});
		menu.add(block);
		JMenuItem watching = new JMenuItem("Watch " + r.getName());
		watching.addActionListener(e -> watch.add(r.getId(), r.getName(), r.getBuy(), r.getSell()));
		menu.add(watching);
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

	private void updatePager()
	{
		prev.setEnabled(offset > 0);
		next.setEnabled(offset + pageSize() < total);
	}
}
