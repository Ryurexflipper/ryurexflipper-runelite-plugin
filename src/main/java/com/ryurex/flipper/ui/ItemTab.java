package com.ryurex.flipper.ui;

import com.ryurex.flipper.api.ApiResult;
import com.ryurex.flipper.api.ItemPage;
import com.ryurex.flipper.api.MarketPage;
import com.ryurex.flipper.api.MarketRow;
import com.ryurex.flipper.api.RyurexApiClient;
import com.ryurex.flipper.tracking.AccountBook;
import com.ryurex.flipper.tracking.BuyLimits;
import com.ryurex.flipper.tracking.Watchlist;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import com.ryurex.flipper.tracking.BlockList;
import com.ryurex.flipper.tracking.GeHint;
import net.runelite.client.util.LinkBrowser;

/** Look up one item: current prices after tax, a price chart (24h, 7d, 30d) and the numbers behind it. */
class ItemTab implements Tab
{
	private static final String[] RANGES = {"1h", "6h", "24h", "7d", "30d"};

	private final RyurexApiClient api;
	private final IconCache icons;
	private final JPanel root = new JPanel(new BorderLayout(0, 4));
	private final JTextField search = new JTextField();
	private final JPanel results = new JPanel();
	private final JPanel detail = new JPanel();
	private final JLabel status = Cards.text("Type an item name", Theme.MUTED);
	private final PriceChart chart = new PriceChart();
	private final JLabel name = new JLabel(" ");
	private final JLabel icon = new JLabel();
	// Label column takes only what it needs; the two value columns share the rest, so exact prices never clip.
	private final JPanel table = new Theme.Round(new java.awt.GridBagLayout(), Theme.PANEL, true);
	private int tableCells;
	/** Averages and volume live in their own tables below, so the "Now" column has the full width for big prices. */
	private final JPanel avgTable = new Theme.Round(new java.awt.GridBagLayout(), Theme.PANEL, true);
	private int avgCells;
	private final JPanel volTable = new Theme.Round(new java.awt.GridBagLayout(), Theme.PANEL, true);
	private int volCells;
	private final JButton backButton = Theme.button("Back", Theme.PANEL_2);
	private Runnable backAction;
	private final JLabel meta = Cards.text(" ", Theme.MUTED);
	private Section nowSec, avgSec, volSec, recipesSec, tradesSec;
	/** History view state: Per item (true) or Every trade; which Per item tab ("offers" or "flips"); page. */
	private boolean historyGrouped = true;
	private String historyTab = "offers";
	private int historyPage = 0;
	private static final int HISTORY_PAGE = 10;
	private final JLabel buyStat = Cards.text(" ", Theme.CYAN);
	private final JLabel sellStat = Cards.text(" ", Theme.GOLD);
	private final JLabel volume = Cards.text(" ", Theme.MUTED);
	private final JToggleButton[] rangeButtons = new JToggleButton[RANGES.length];
	private final Timer debounce;

	private int itemId;
	private String itemName = "";
	private int range = 2;   // 24h
	private final Watchlist watch;
	private final com.ryurex.flipper.tracking.Favorites favorites;
	private final BuyLimits limits;
	private final AccountBook accounts;
	private final GeHint geHint;
	private Runnable blockRefresh = () ->
	{
	};
	private Runnable starRefresh = () ->
	{
	};
	private Runnable watchRefresh = () ->
	{
	};
	private long lastBuy;
	private long lastSell;
	private boolean inFlight;
	private long loadedAtMs;
	private int searchToken;
	private final com.ryurex.flipper.tracking.FlipLog flipLog;
	private final JPanel myTrades = new JPanel();
	private final JPanel myRecipes = new JPanel();
	private final com.ryurex.flipper.tracking.TradeLog tradeLog;
	private final com.ryurex.flipper.tracking.RecipeBook recipeBook;
	/** Recipes from the Intel menus, loaded once in a while so an item can say which recipes use it. */
	private final java.util.List<com.ryurex.flipper.api.IntelPage.Row> recipeIndex = new java.util.ArrayList<>();
	private final java.util.Map<com.ryurex.flipper.api.IntelPage.Row, String> recipeTabs = new java.util.IdentityHashMap<>();
	private long recipeIndexAtMs;
	private boolean recipeIndexLoading;
	private final boolean developerMode;

	ItemTab(RyurexApiClient api, IconCache icons, Watchlist watch, com.ryurex.flipper.tracking.Favorites favorites, BuyLimits limits, AccountBook accounts, GeHint geHint, BlockList blocked,
		com.ryurex.flipper.tracking.FlipLog flipLog, com.ryurex.flipper.tracking.TradeLog tradeLog,
		com.ryurex.flipper.tracking.RecipeBook recipeBook, boolean developerMode)
	{
		this.flipLog = flipLog;
		this.tradeLog = tradeLog;
		this.recipeBook = recipeBook;
		tradeLog.addListener(() -> Edt.run(this::renderMyTrades));
		recipeBook.addListener(() -> Edt.run(this::renderRecipes));
		this.developerMode = developerMode;
		// keep the recipe catalog fresh in the background so sales are matched to recipes without opening anything
		javax.swing.Timer catalogTimer = new javax.swing.Timer(5 * 60_000, e -> loadRecipeIndex());
		catalogTimer.setInitialDelay(20_000);
		catalogTimer.start();
		flipLog.addListener(() -> Edt.run(this::renderMyTrades));
		this.geHint = geHint;
		this.limits = limits;
		this.accounts = accounts;
		this.watch = watch;
		this.favorites = favorites;
		this.api = api;
		this.icons = icons;
		Theme.surface(root, Theme.BG);
		DashboardTab.style(search);
		search.setToolTipText("Item name");

		JPanel top = new JPanel(new BorderLayout(0, 3));
		Theme.surface(top, Theme.BG);
		backButton.setVisible(false);
		backButton.addActionListener(e ->
		{
			Runnable r = backAction;
			backAction = null;
			backButton.setVisible(false);
			if (r != null)
			{
				r.run();
			}
		});
		JPanel head0 = new JPanel(new BorderLayout(0, 3));
		Theme.surface(head0, Theme.BG);
		head0.add(backButton, BorderLayout.NORTH);
		head0.add(search, BorderLayout.CENTER);
		top.add(head0, BorderLayout.NORTH);
		top.add(status, BorderLayout.SOUTH);
		root.add(top, BorderLayout.NORTH);

		results.setLayout(new BoxLayout(results, BoxLayout.Y_AXIS));
		Theme.surface(results, Theme.BG);

		detail.setLayout(new BoxLayout(detail, BoxLayout.Y_AXIS));
		Theme.surface(detail, Theme.BG);
		name.setFont(Theme.title());
		name.setForeground(Theme.TEXT);
		JPanel head = new JPanel(new BorderLayout(6, 0));
		Theme.surface(head, Theme.BG);
		icon.setPreferredSize(new Dimension(34, 32));
		head.add(icon, BorderLayout.WEST);
		JPanel nameBox = new JPanel(new BorderLayout());
		nameBox.setOpaque(false);
		nameBox.add(name, BorderLayout.CENTER);
		nameBox.add(meta, BorderLayout.SOUTH);
		head.add(nameBox, BorderLayout.CENTER);
		detail.add(left(head));

		JPanel ranges = new JPanel(new GridLayout(1, RANGES.length, 2, 0));
		Theme.surface(ranges, Theme.BG);
		ButtonGroup group = new ButtonGroup();
		for (int i = 0; i < RANGES.length; i++)
		{
			final int idx = i;
			JToggleButton b = new Theme.RoundToggle(RANGES[i]);
			b.addActionListener(e ->
			{
				range = idx;
				loadDetail(true);
			});
			group.add(b);
			ranges.add(b);
			rangeButtons[i] = b;
		}
		rangeButtons[range].setSelected(true);
		detail.add(left(ranges));
		detail.add(left(chart));
		JButton bigChart = Theme.button("Open big chart", Theme.PANEL_2);
		bigChart.setToolTipText("Opens this item's chart in its own window, larger, with every timeframe");
		bigChart.addActionListener(e ->
		{
			if (itemId > 0)
			{
				ItemChartWindow.show(api, itemId, itemName, RANGES[range]);
			}
		});
		detail.add(left(bigChart));
		// every block below is a Section: open by default, click its title to fold it
		table.setOpaque(false);
		nowSec = new Section("Right now", table);
		detail.add(nowSec);
		JPanel avgBox = new JPanel();
		avgBox.setOpaque(false);
		avgBox.setLayout(new BoxLayout(avgBox, BoxLayout.Y_AXIS));
		avgTable.setOpaque(false);
		avgTable.setAlignmentX(0f);
		buyStat.setAlignmentX(0f);
		sellStat.setAlignmentX(0f);
		avgBox.add(avgTable);
		avgBox.add(buyStat);
		avgBox.add(sellStat);
		avgSec = new Section("Average", avgBox);
		detail.add(avgSec);
		volTable.setOpaque(false);
		volSec = new Section("Traded", volTable);
		detail.add(volSec);
		// What you already did with this item, straight from the flips the plugin logged on this computer.
		// One history section, laid out like Tracking > Trades: Per item (stats plus Offers / Flips tabs) or Every trade.
		myTrades.setLayout(new javax.swing.BoxLayout(myTrades, javax.swing.BoxLayout.Y_AXIS));
		myTrades.setOpaque(false);
		tradesSec = new Section("Your history", myTrades);
		detail.add(tradesSec);
		myRecipes.setLayout(new javax.swing.BoxLayout(myRecipes, javax.swing.BoxLayout.Y_AXIS));
		myRecipes.setOpaque(false);
		recipesSec = new Section("Recipe flips", myRecipes);
		detail.add(recipesSec);
		JButton open = Theme.button("Open on site (ryurexflipper.bond)", Theme.PANEL_2);
		open.addActionListener(e -> LinkBrowser.browse(Fmt.itemUrl(itemName)));
		JButton watchBtn = Theme.button("Add to watchlist", Theme.PANEL_2);
		watchBtn.setToolTipText("Adds this item to your watchlist; it syncs to your account, the desktop app and the website");
		watchBtn.addActionListener(e ->
		{
			watch.add(itemId, itemName, lastBuy, lastSell);
			watchBtn.setText("On your watchlist");
		});
		watchRefresh = () -> watchBtn.setText(watch.contains(itemId) ? "On your watchlist" : "Add to watchlist");
		JButton starBtn = Theme.button("Star on site", Theme.PANEL_2);
		starBtn.setToolTipText("Adds or removes this item from your favourites on your Ryurex account (also shown on the website and in the desktop app)");
		starBtn.addActionListener(e ->
		{
			boolean now = !favorites.contains(itemName);
			starBtn.setEnabled(false);
			favorites.set(itemName, now, state -> Edt.run(() ->
			{
				starBtn.setText(state ? "Starred (click to undo)" : "Star (favourite)");
				starBtn.setEnabled(true);
			}));
		});
		starRefresh = () -> starBtn.setText(favorites.contains(itemName) ? "Starred (click to undo)" : "Star (favourite)");
		JButton blockBtn = Theme.button("Block this item", Theme.PANEL_2);
		blockBtn.addActionListener(e ->
		{
			if (blocked.contains(itemId))
			{
				blocked.unblock(itemId);
				blockBtn.setText("Block this item");
			}
			else
			{
				blocked.block(itemId, itemName);
				blockBtn.setText("Blocked (click to undo)");
			}
		});
		blockRefresh = () -> blockBtn.setText(blocked.contains(itemId) ? "Blocked (click to undo)" : "Block this item");
		detail.add(left(watchBtn));
		detail.add(left(starBtn));
		detail.add(left(blockBtn));
		detail.add(left(open));
		if (developerMode)
		{
			}
		detail.setVisible(false);

		JPanel body = new JPanel();
		body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
		Theme.surface(body, Theme.BG);
		body.add(results);
		body.add(detail);
		JScrollPane scroll = Theme.scroll(body);
		root.add(scroll, BorderLayout.CENTER);

		debounce = new Timer(400, e -> runSearch());
		debounce.setRepeats(false);
		search.getDocument().addDocumentListener(new DocumentListener()
		{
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
	}

	private static JComponent left(JComponent c)
	{
		JPanel p = new JPanel(new BorderLayout());
		Theme.surface(p, Theme.BG);
		p.setBorder(BorderFactory.createEmptyBorder(2, 0, 2, 0));
		p.add(c, BorderLayout.CENTER);
		p.setAlignmentX(0f);
		return p;
	}

	@Override
	public String title()
	{
		return "Item";
	}

	@Override
	public JComponent view()
	{
		return root;
	}

	@Override
	public void refresh(boolean force)
	{
		if (itemId > 0)
		{
			loadDetail(force);
		}
	}

	private void runSearch()
	{
		setBack("", null);
		String q = search.getText().trim();
		if (q.length() < 2)
		{
			results.removeAll();
			results.revalidate();
			results.repaint();
			status.setText("Type an item name");
			return;
		}
		final int token = ++searchToken;
		status.setForeground(Theme.MUTED);
		status.setText("Searching...");
		Map<String, String> m = new LinkedHashMap<>();
		m.put("q", q);
		m.put("sort", "volume");
		m.put("window", "latest");
		m.put("limit", "6");
		api.get("api/v1/plugin/market", m, "", MarketPage.class, r -> Edt.run(() -> onSearch(token, r)));
	}

	private void onSearch(int token, ApiResult<MarketPage> r)
	{
		if (token != searchToken)
		{
			return;
		}
		if (!r.isOk())
		{
			status.setForeground(Theme.WARN);
			status.setText(r.getMessage().isEmpty() ? "Search failed" : r.getMessage());
			return;
		}
		results.removeAll();
		for (MarketRow row : r.getValue().getRows())
		{
			JLabel nameLabel = Cards.text(Fmt.gp(row.getBuy()), Theme.MUTED);
			JPanel card = Cards.itemCard(icons, row.getId(), row.getName(), null, nameLabel, Cards.text(row.getGrade(), Cards.gradeColor(row.getGrade())), "Click to view");
			results.add(card);
		}
		results.revalidate();
		results.repaint();
		status.setText(r.getValue().getRows().isEmpty() ? "No item found" : " ");
	}

	/** Offer a way back to where the user came from; cleared once used or when they search again. */
	void setBack(String where, Runnable action)
	{
		backAction = action;
		backButton.setText("< Back to " + where);
		backButton.setVisible(action != null);
	}

	private void cell(String text, java.awt.Color color, boolean bold)
	{
		tableCells = cellIn(table, tableCells, 2, text, color, bold);
	}

	private void avgCell(String text, java.awt.Color color, boolean bold)
	{
		avgCells = cellIn(avgTable, avgCells, 2, text, color, bold);
	}

	private void volCell(String text, java.awt.Color color, boolean bold)
	{
		volCells = cellIn(volTable, volCells, 4, text, color, bold);
	}

	/** Adds one label to a grid of {@code cols} columns (first column left, the rest right-aligned); returns the next index. */
	private static int cellIn(JPanel target, int index, int cols, String text, java.awt.Color color, boolean bold)
	{
		JLabel l = Cards.text(text, color);
		if (bold)
		{
			l.setFont(Theme.body().deriveFont(java.awt.Font.BOLD));
		}
		int col = index % cols;
		java.awt.GridBagConstraints c = new java.awt.GridBagConstraints();
		c.gridx = col;
		c.gridy = index / cols;
		c.weightx = col == 0 ? 0.0 : 1.0;
		c.anchor = col == 0 ? java.awt.GridBagConstraints.WEST : java.awt.GridBagConstraints.EAST;
		c.fill = java.awt.GridBagConstraints.HORIZONTAL;
		c.insets = new java.awt.Insets(0, col == 0 ? 0 : 4, 1, 0);
		if (col != 0)
		{
			l.setHorizontalAlignment(javax.swing.SwingConstants.RIGHT);
		}
		target.add(l, c);
		return index + 1;
	}

	/** Lowest buy, highest sell and the 2% tax, now and on average, always visible. */
	private void fillTable(MarketRow it, ItemPage.Chart c, String range)
	{
		long buyNow = it.getBuy();
		long sellNow = it.getSell();
		long buyAvg = c.getLow().getAvg();
		long sellAvg = c.getHigh().getAvg();
		// the server says whether this item pays tax; follow it instead of guessing
		boolean taxed = !(it.getMargin() == it.getMarginNet() && sellNow >= 50);
		long taxNow = taxed ? Math.max(0, it.getMargin() - it.getMarginNet()) : 0;
		long taxAvg = taxed ? Fmt.geTax(sellAvg) : 0;
		long netNow = sellNow - taxNow;
		long netAvg = sellAvg - taxAvg;
		long profitNow = netNow - buyNow;
		long profitAvg = netAvg - buyAvg;
		// lowest sell price that gets your buy price back after tax
		long breakEven = buyNow;
		if (taxed && buyNow > 0)
		{
			while (breakEven - Fmt.geTax(breakEven) < buyNow)
			{
				breakEven++;
			}
		}
		// Now: full-width exact prices, nothing else in the way
		table.removeAll();
		tableCells = 0;
		cell("Buy", Theme.OK, false);
		cell(Fmt.exact(buyNow), Theme.OK, true);
		cell("Sell", Theme.BAD, false);
		cell(Fmt.exact(sellNow), Theme.BAD, true);
		cell(taxed ? "Tax (2%)" : "Tax", Theme.GOLD, false);
		cell(taxed ? Fmt.exact(taxNow) : "none", Theme.GOLD, true);
		cell("After tax", Theme.TEXT, false);
		cell(Fmt.exact(netNow), Theme.TEXT, true);
		cell("Profit", Theme.TEXT, false);
		cell(Fmt.signedExact(profitNow), Cards.profitColor(profitNow), true);
		cell("Break-even", Theme.MUTED, false);
		cell(buyNow > 0 ? Fmt.exact(breakEven) : "-", Theme.TEXT, true);
		table.revalidate();
		table.repaint();
		// Averages over the chosen range: their own table
		avgTable.removeAll();
		avgCells = 0;
		avgSec.setTitle("Average, last " + range);
		avgCell("Buy", Theme.OK, false);
		avgCell(buyAvg > 0 ? Fmt.exact(buyAvg) : "-", Theme.OK, false);
		avgCell("Sell", Theme.BAD, false);
		avgCell(sellAvg > 0 ? Fmt.exact(sellAvg) : "-", Theme.BAD, false);
		avgCell(taxed ? "Tax (2%)" : "Tax", Theme.GOLD, false);
		avgCell(taxed && sellAvg > 0 ? Fmt.exact(taxAvg) : "-", Theme.GOLD, false);
		avgCell("After tax", Theme.TEXT, false);
		avgCell(sellAvg > 0 ? Fmt.exact(netAvg) : "-", Theme.TEXT, false);
		avgCell("Profit", Theme.TEXT, false);
		avgCell(buyAvg > 0 && sellAvg > 0 ? Fmt.signedExact(profitAvg) : "-", Cards.profitColor(profitAvg), false);
		avgTable.revalidate();
		avgTable.repaint();
	}

	/** Exact below a million (it fits), 1.05M style from there up so big numbers are never cut off. */
	private static String vol(long v)
	{
		return v >= 1_000_000 ? Fmt.compact(v) : Fmt.exact(v);
	}

	/** Traded volume per window as a table: bought, sold, total (and how lopsided it is). */
	private void fillVolume(ItemPage page)
	{
		volTable.removeAll();
		volCells = 0;
		volCell("Window", Theme.MUTED, false);
		volCell("Bought", Theme.OK, false);
		volCell("Sold", Theme.BAD, false);
		volCell("Total", Theme.MUTED, false);
		for (String w : new String[] {"1h", "6h", "24h", "7d", "30d"})
		{
			ItemPage.Volume v = page.getVolumes().get(w);
			volCell(w, Theme.MUTED, false);
			volCell(v == null ? "-" : vol(v.getBuy()), Theme.OK, false);
			volCell(v == null ? "-" : vol(v.getSell()), Theme.BAD, false);
			volCell(v == null ? "-" : vol(v.getBuy() + v.getSell()), Theme.TEXT, true);
		}
		volTable.revalidate();
		volTable.repaint();
	}

	/** Show this item (called when a row anywhere in the panel is clicked). */
	void showItem(int id, String itemLabel)
	{
		itemId = id;
		itemName = itemLabel;
		name.setText(itemLabel);
		icon.setIcon(null);
		icons.bind(itemId, icon);
		renderMyTrades();
		renderRecipes();
		results.removeAll();
		results.revalidate();
		results.repaint();
		detail.setVisible(true);
		loadDetail(true);
	}

	private void loadDetail(boolean force)
	{
		if (itemId <= 0 || inFlight || (!force && System.currentTimeMillis() - loadedAtMs < 20_000))
		{
			return;
		}
		inFlight = true;
		final int asked = itemId;
		Map<String, String> m = new LinkedHashMap<>();
		m.put("id", String.valueOf(itemId));
		m.put("range", RANGES[range]);
		status.setForeground(Theme.MUTED);
		status.setText("Loading...");
		api.get("api/v1/plugin/item", m, "", ItemPage.class, r -> Edt.run(() -> onDetail(asked, r)));
	}

	private void onDetail(int asked, ApiResult<ItemPage> r)
	{
		inFlight = false;
		if (asked != itemId)
		{
			loadDetail(true);
			return;
		}
		if (!r.isOk())
		{
			status.setForeground(Theme.WARN);
			status.setText(r.getMessage().isEmpty() ? "Could not load item" : r.getMessage());
			return;
		}
		loadedAtMs = System.currentTimeMillis();
		ItemPage page = r.getValue();
		MarketRow it = page.getItem();
		lastBuy = it.getBuy();
		lastSell = it.getSell();
		geHint.target(it, itemName);
		blockRefresh.run();
		starRefresh.run();
		watchRefresh.run();
		ItemPage.Chart c = page.getChart();
		chart.setPoints(c.getPoints());
		fillTable(it, c, page.getRange());
		fillVolume(page);
		String usedNote = limits.describe(accounts.current(), it.getId(), it.getLimit());
		meta.setText("Limit " + Fmt.exact(it.getLimit()) + (usedNote.isEmpty() ? "" : " (" + usedNote + ")")
			+ " · alch " + Fmt.exact(it.getHighAlch()));
		String grade = it.getGrade() == null ? "" : it.getGrade().trim();
		name.setText(grade.isEmpty() ? itemName : "<html>" + ConnectPanel.escape(itemName) + " <span style='color:"
			+ Cards.hex(Cards.gradeColor(grade)) + "'>[" + ConnectPanel.escape(grade) + "]</span></html>");
		status.setText(" ");
		renderMyTrades();
		renderRecipes();
	}

	/**
	 * Your history of this item, laid out like Tracking > Trades: a Per item / Every trade switch. Per item shows
	 * the totals plus Offers and Flips tabs (ten per page, each with a delete button); Every trade lists each buy
	 * and sell. Hidden when the item has no trades and no flips.
	 */
	private void renderMyTrades()
	{
		myTrades.removeAll();
		if (itemId > 0)
		{
			java.util.List<com.ryurex.flipper.tracking.TradeLog.Trade> trades = tradeLog.forItem(itemId, null, 100_000);
			java.util.List<com.ryurex.flipper.tracking.FlipLog.Flip> flips = new java.util.ArrayList<>();
			for (com.ryurex.flipper.tracking.FlipLog.Flip f : flipLog.recent(100_000, null))
			{
				if (f.itemId == itemId)
				{
					flips.add(f);
				}
			}
			if (!trades.isEmpty() || !flips.isEmpty())
			{
				flipLog.learn(itemId, itemName);   // so the cards show the real name
				renderHistory(trades, flips);
			}
		}
		tradesSec.showIf(myTrades.getComponentCount() > 0);
		myTrades.revalidate();
		myTrades.repaint();
	}

	private void renderHistory(java.util.List<com.ryurex.flipper.tracking.TradeLog.Trade> trades,
		java.util.List<com.ryurex.flipper.tracking.FlipLog.Flip> flips)
	{
		long now = System.currentTimeMillis() / 1000;
		long buyQty = 0;
		long buyGp = 0;
		long sellQty = 0;
		long sellGp = 0;
		for (com.ryurex.flipper.tracking.TradeLog.Trade t : trades)
		{
			if (t.buy)
			{
				buyQty += t.qty;
				buyGp += t.price * t.qty;
			}
			else
			{
				sellQty += t.qty;
				sellGp += t.price * t.qty;
			}
		}
		long profit = 0;
		long flipped = 0;
		long cost = 0;
		for (com.ryurex.flipper.tracking.FlipLog.Flip f : flips)
		{
			profit += f.profit;
			flipped += f.qty;
			cost += f.buy * f.qty;
		}
		tradesSec.setTitle("Your history (" + trades.size() + " trades, " + flips.size() + " flips)");

		JPanel mode = new JPanel(new java.awt.GridLayout(1, 2, 3, 0));
		mode.setOpaque(false);
		mode.setAlignmentX(0f);
		mode.setMaximumSize(new java.awt.Dimension(Integer.MAX_VALUE, 26));
		mode.setBorder(javax.swing.BorderFactory.createEmptyBorder(0, 0, 4, 0));
		javax.swing.JToggleButton perItem = new Theme.RoundToggle("Per item");
		javax.swing.JToggleButton every = new Theme.RoundToggle("Every trade");
		javax.swing.ButtonGroup bg = new javax.swing.ButtonGroup();
		bg.add(perItem);
		bg.add(every);
		perItem.setSelected(historyGrouped);
		every.setSelected(!historyGrouped);
		perItem.addActionListener(e ->
		{
			historyGrouped = true;
			historyPage = 0;
			renderMyTrades();
		});
		every.addActionListener(e ->
		{
			historyGrouped = false;
			historyPage = 0;
			renderMyTrades();
		});
		mode.add(perItem);
		mode.add(every);
		myTrades.add(mode);

		if (historyGrouped)
		{
			JPanel box = new Theme.Round(new java.awt.BorderLayout(), Theme.PANEL, true);
			box.setLayout(new javax.swing.BoxLayout(box, javax.swing.BoxLayout.Y_AXIS));
			box.setBorder(javax.swing.BorderFactory.createEmptyBorder(4, 8, 6, 8));
			box.setAlignmentX(0f);
			box.add(statLine("Total profit", Fmt.signedExact(profit), Cards.profitColor(profit)));
			box.add(statLine("Avg profit each", flipped > 0 ? Fmt.signedExact(profit / flipped) : "-", Cards.profitColor(profit)));
			box.add(statLine("Avg ROI", cost > 0 ? Fmt.pct(profit * 100.0 / cost) : "-", Cards.profitColor(profit)));
			box.add(statLine("Quantity flipped", Fmt.exact(flipped), Theme.TEXT));
			box.add(statLine("Quantity bought", Fmt.exact(buyQty), Theme.TEXT));
			box.add(statLine("Quantity sold", Fmt.exact(sellQty), Theme.TEXT));
			box.add(statLine("Avg buy price", buyQty > 0 ? Fmt.exact(buyGp / buyQty) : "-", Theme.TEXT));
			box.add(statLine("Avg sell price", sellQty > 0 ? Fmt.exact(sellGp / sellQty) : "-", Theme.TEXT));
			JPanel tabs = new JPanel(new java.awt.GridLayout(1, 2, 3, 0));
			tabs.setOpaque(false);
			tabs.setAlignmentX(0f);
			tabs.setMaximumSize(new java.awt.Dimension(Integer.MAX_VALUE, 26));
			tabs.setBorder(javax.swing.BorderFactory.createEmptyBorder(6, 0, 4, 0));
			javax.swing.JToggleButton offersBtn = new Theme.RoundToggle("Offers (" + trades.size() + ")");
			javax.swing.JToggleButton flipsBtn = new Theme.RoundToggle("Flips (" + flips.size() + ")");
			offersBtn.setSelected("offers".equals(historyTab));
			flipsBtn.setSelected("flips".equals(historyTab));
			offersBtn.addActionListener(e ->
			{
				historyTab = "offers";
				historyPage = 0;
				renderMyTrades();
			});
			flipsBtn.addActionListener(e ->
			{
				historyTab = "flips";
				historyPage = 0;
				renderMyTrades();
			});
			tabs.add(offersBtn);
			tabs.add(flipsBtn);
			box.add(tabs);
			box.setMaximumSize(new java.awt.Dimension(Integer.MAX_VALUE, box.getPreferredSize().height));
			box.setBorder(javax.swing.BorderFactory.createCompoundBorder(
				javax.swing.BorderFactory.createEmptyBorder(0, 0, 3, 0), box.getBorder()));
			myTrades.add(box);
		}

		boolean showFlips = historyGrouped && "flips".equals(historyTab);
		int total = showFlips ? flips.size() : trades.size();
		int pages = Math.max(1, (total + HISTORY_PAGE - 1) / HISTORY_PAGE);
		int page = Math.min(historyPage, pages - 1);
		for (int i = page * HISTORY_PAGE; i < Math.min(total, (page + 1) * HISTORY_PAGE); i++)
		{
			if (showFlips)
			{
				com.ryurex.flipper.tracking.FlipLog.Flip f = flips.get(i);
				addHistoryRow(Cards.flipCard(icons, flipLog, accounts, f, now), "Delete this flip", () -> flipLog.delete(f));
			}
			else
			{
				com.ryurex.flipper.tracking.TradeLog.Trade t = trades.get(i);
				addHistoryRow(Cards.tradeCard(icons, t.itemId, itemName, t.buy, t.qty, t.price, t.ts, now, t.manual),
					"Delete this offer from the plugin's trade log", () -> tradeLog.delete(t));
			}
		}
		if (pages > 1)
		{
			JPanel nav = new JPanel(new java.awt.BorderLayout());
			nav.setOpaque(false);
			nav.setAlignmentX(0f);
			nav.setMaximumSize(new java.awt.Dimension(Integer.MAX_VALUE, 26));
			javax.swing.JButton prev = Theme.button("<", Theme.PANEL_2);
			javax.swing.JButton next = Theme.button(">", Theme.PANEL_2);
			prev.setEnabled(page > 0);
			next.setEnabled(page < pages - 1);
			prev.addActionListener(e ->
			{
				historyPage = page - 1;
				renderMyTrades();
			});
			next.addActionListener(e ->
			{
				historyPage = page + 1;
				renderMyTrades();
			});
			JLabel label = Cards.text("Page " + (page + 1) + " of " + pages, Theme.MUTED);
			label.setHorizontalAlignment(javax.swing.SwingConstants.CENTER);
			nav.add(prev, java.awt.BorderLayout.WEST);
			nav.add(label, java.awt.BorderLayout.CENTER);
			nav.add(next, java.awt.BorderLayout.EAST);
			myTrades.add(nav);
		}
	}

	private static JComponent statLine(String label, String value, java.awt.Color color)
	{
		JPanel p = new JPanel(new java.awt.BorderLayout());
		p.setOpaque(false);
		p.add(Cards.text(label, Theme.MUTED), java.awt.BorderLayout.WEST);
		p.add(Cards.text(value, color), java.awt.BorderLayout.EAST);
		p.setAlignmentX(0f);
		p.setMaximumSize(new java.awt.Dimension(Integer.MAX_VALUE, p.getPreferredSize().height));
		return p;
	}

	/** A history card with a small delete button on its right. The log listeners re-render after a delete. */
	private void addHistoryRow(JPanel card, String tip, Runnable delete)
	{
		JPanel row = new JPanel(new java.awt.BorderLayout(3, 0));
		row.setOpaque(false);
		row.setAlignmentX(0f);
		row.add(card, java.awt.BorderLayout.CENTER);
		javax.swing.JButton del = Theme.button("x", Theme.PANEL_2);
		del.setToolTipText(tip);
		del.addActionListener(e -> delete.run());
		row.add(del, java.awt.BorderLayout.EAST);
		row.setMaximumSize(new java.awt.Dimension(Integer.MAX_VALUE, row.getPreferredSize().height));
		row.setBorder(javax.swing.BorderFactory.createEmptyBorder(0, 0, 3, 0));
		myTrades.add(row);
	}

	private static boolean uses(com.ryurex.flipper.api.IntelPage.Row r, int id)
	{
		for (com.ryurex.flipper.api.IntelPage.Part p : r.getInputs())
		{
			if (p.getId() == id)
			{
				return true;
			}
		}
		for (com.ryurex.flipper.api.IntelPage.Part p : r.getOutputs())
		{
			if (p.getId() == id)
			{
				return true;
			}
		}
		return false;
	}

	private void loadRecipeIndex()
	{
		long now = System.currentTimeMillis();
		if (recipeIndexLoading || now - recipeIndexAtMs < 10 * 60_000L)
		{
			return;
		}
		recipeIndexLoading = true;
		String[] tabs = {"potions", "saplings", "sets", "crafting", "alch", "herblore"};
		java.util.concurrent.atomic.AtomicInteger left = new java.util.concurrent.atomic.AtomicInteger(tabs.length);
		java.util.List<com.ryurex.flipper.api.IntelPage.Row> fresh = new java.util.concurrent.CopyOnWriteArrayList<>();
		java.util.Map<com.ryurex.flipper.api.IntelPage.Row, String> freshTabs = new java.util.concurrent.ConcurrentHashMap<>();
		for (String tab : tabs)
		{
			Map<String, String> q = new LinkedHashMap<>();
			q.put("tab", tab);
			q.put("limit", "100");
			api.get("api/v1/plugin/intelligence", q, "", com.ryurex.flipper.api.IntelPage.class, r ->
			{
				if (r.isOk())
				{
					for (com.ryurex.flipper.api.IntelPage.Row row : r.getValue().getRows())
					{
						fresh.add(row);
						freshTabs.put(row, tab);
					}
				}
				if (left.decrementAndGet() == 0)
				{
					Edt.run(() ->
					{
						recipeIndex.clear();
						recipeIndex.addAll(fresh);
						recipeTabs.clear();
						recipeTabs.putAll(freshTabs);
						recipeIndexAtMs = System.currentTimeMillis();
						recipeIndexLoading = false;
						publishCatalog();
						renderRecipes();
					});
				}
			});
		}
	}

	/** Recipes this item is part of: whether you follow one already, or a button to start following it. */
	private void renderRecipes()
	{
		myRecipes.removeAll();
		if (itemId > 0)
		{
			loadRecipeIndex();
			boolean any = false;
			for (com.ryurex.flipper.api.IntelPage.Row r : recipeIndex)
			{
				if (r.getInputs().isEmpty() || r.getOutputs().isEmpty() || !uses(r, itemId))
				{
					continue;
				}
				if (!any)
				{
					any = true;
				}
				String title = r.getLabel().isEmpty() ? r.getName() : r.getLabel();
				// same key format as the Intel tab ("tab:key"), so both tabs agree on what is followed
				String key = recipeTabs.getOrDefault(r, "") + ":" + r.getKey();
				boolean followed = recipeBook.tracking(key);
				JLabel l = Cards.text(title + " · " + Fmt.signedGp(r.getProfit()) + " each", Cards.profitColor(r.getProfit()));
				l.setAlignmentX(0f);
				myRecipes.add(l);
				JLabel p = Cards.text("Buy " + Fmt.exact(r.getBuy()) + " > Sell " + Fmt.exact(r.getSell()), Theme.MUTED);
				p.setAlignmentX(0f);
				myRecipes.add(p);
				JButton b = Theme.button(followed ? "Following" : "Recipe flip", Theme.PANEL);
				b.setEnabled(!followed);
				b.setAlignmentX(0f);
				b.addActionListener(e ->
				{
					recipeBook.track(key, title, toRecipeParts(r.getInputs()), toRecipeParts(r.getOutputs()));
				});
				myRecipes.add(b);
			}
		}
		recipesSec.showIf(myRecipes.getComponentCount() > 0);
		myRecipes.revalidate();
		myRecipes.repaint();
	}

	/** Hands every known recipe to the recipe book, which registers the ones your trades already match. */
	private void publishCatalog()
	{
		java.util.List<com.ryurex.flipper.tracking.RecipeBook.Recipe> cands = new java.util.ArrayList<>();
		for (com.ryurex.flipper.api.IntelPage.Row r : recipeIndex)
		{
			if (r.getInputs().isEmpty() || r.getOutputs().isEmpty())
			{
				continue;
			}
			com.ryurex.flipper.tracking.RecipeBook.Recipe c = new com.ryurex.flipper.tracking.RecipeBook.Recipe();
			c.key = recipeTabs.getOrDefault(r, "") + ":" + r.getKey();
			c.label = r.getLabel().isEmpty() ? r.getName() : r.getLabel();
			c.inputs = toRecipeParts(r.getInputs());
			c.outputs = toRecipeParts(r.getOutputs());
			cands.add(c);
		}
		recipeBook.setCatalog(cands);
	}

	private static java.util.List<com.ryurex.flipper.tracking.RecipeBook.Part> toRecipeParts(
		java.util.List<com.ryurex.flipper.api.IntelPage.Part> in)
	{
		java.util.List<com.ryurex.flipper.tracking.RecipeBook.Part> out = new java.util.ArrayList<>();
		for (com.ryurex.flipper.api.IntelPage.Part p : in)
		{
			com.ryurex.flipper.tracking.RecipeBook.Part x = new com.ryurex.flipper.tracking.RecipeBook.Part();
			x.id = p.getId();
			x.name = p.getName();
			x.qty = p.getQty();
			out.add(x);
		}
		return out;
	}
}
