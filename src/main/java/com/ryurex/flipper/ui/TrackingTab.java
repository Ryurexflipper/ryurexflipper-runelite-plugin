package com.ryurex.flipper.ui;

import com.ryurex.flipper.api.ApiResult;
import com.ryurex.flipper.api.FlipRow;
import com.ryurex.flipper.api.RyurexApiClient;
import com.ryurex.flipper.api.MarketRow;
import com.ryurex.flipper.api.TrackingPage;
import com.ryurex.flipper.tracking.OfferSnapshot;
import com.ryurex.flipper.tracking.AccountBook;
import com.ryurex.flipper.tracking.FlipLog;
import com.ryurex.flipper.tracking.TimeRange;
import com.ryurex.flipper.tracking.RecipeBook;
import com.ryurex.flipper.tracking.SessionLog;
import com.ryurex.flipper.tracking.SlotBoard;
import net.runelite.api.GrandExchangeOfferState;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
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

/** Your flips (same data as the website's Tracking page): profit summary plus open and closed rows. */
class TrackingTab implements Tab
{
	private static final String PATH = "api/v1/plugin/tracking";

	private final RyurexApiClient api;
	private final IconCache items;
	private final JPanel root = new JPanel(new BorderLayout(0, Theme.GAP));
	private final JComboBox<String> filter = new JComboBox<>(new String[]{"All flips", "Open", "Closed"});
	private final JComboBox<String> rangeBox = new JComboBox<>(TimeRange.LABELS);
	private static final String[] SORTS = {"Newest first", "Oldest first", "Highest profit", "Lowest profit", "Item A-Z"};
	private final JComboBox<String> sortBox = new JComboBox<>(SORTS);
	private final javax.swing.JTextField searchField = new javax.swing.JTextField();
	private final javax.swing.Timer searchDelay;
	private final JPanel details = new JPanel();
	private java.util.List<FlipRow> lastRows = new java.util.ArrayList<>();
	private TrackingPage.Summary lastSummary;
	private final JLabel periodTitle = Cards.text("Total profit", Theme.GOLD);
	private final JLabel bigProfit = new JLabel("0 gp", javax.swing.SwingConstants.CENTER);
	private final JLabel statRoi = Cards.text(" ", Theme.TEXT);
	private final JLabel statFlips = Cards.text(" ", Theme.TEXT);
	private final JLabel statTax = Cards.text(" ", Theme.TEXT);
	private final JPanel recipesPanel = new JPanel();
	private final java.awt.CardLayout viewCards = new java.awt.CardLayout();
	private final JPanel views = new JPanel(viewCards);
	private final java.util.Set<String> openRecipes = new java.util.HashSet<>();
	private final JLabel status = Cards.text(" ", Theme.MUTED);
	private final JPanel list = new JPanel();
	private final JPanel slotsPanel = new JPanel();
	private final SlotBoard board;
	private final SessionLog sessions;
	private final RecipeBook recipeBook;
	private final FlipLog flipLog;
	private final AccountBook accountBook;
	private final UiState ui;
	private final JComboBox<String> accountBox = new JComboBox<>();
	private final java.util.List<String> accountKeys = new java.util.ArrayList<>();
	private boolean loadingAccounts;
	private final com.ryurex.flipper.tracking.TradeLog tradeLog;
	private final JPanel tradesPanel = new JPanel();
	private boolean groupTrades = true;
	private final java.util.Set<Integer> openGroups = new java.util.HashSet<>();
	private boolean inFlight;
	private long loadedAtMs;

	TrackingTab(RyurexApiClient api, IconCache items, SlotBoard board, SessionLog sessions, RecipeBook recipeBook, FlipLog flipLog, com.ryurex.flipper.tracking.TradeLog tradeLog, AccountBook accountBook, UiState ui)
	{
		this.tradeLog = tradeLog;
		this.accountBook = accountBook;
		this.ui = ui;
		this.flipLog = flipLog;
		flipLog.addListener(() -> Edt.run(this::renderSlots));
		this.recipeBook = recipeBook;
		recipeBook.addListener(() -> Edt.run(() ->
		{
			renderRecipes();
			renderTrades();
		}));
		this.board = board;
		this.sessions = sessions;
		this.api = api;
		this.items = items;
		Theme.surface(root, Theme.BG);

		accountBox.setBackground(Theme.INPUT);
		accountBox.setForeground(Theme.TEXT);
		accountBox.setFont(Theme.body());
		// character names are user data: size for a typical one so a long name cannot widen the sidebar
		accountBox.setPrototypeDisplayValue("This account (12 chars)");
		accountBox.setMinimumSize(new java.awt.Dimension(40, 0));
		accountBox.setToolTipText("Which account to show. \"This account\" follows whoever is logged in.");
		accountBox.addActionListener(e ->
		{
			if (!loadingAccounts)
			{
				Map<String, String> m = new LinkedHashMap<>();
				m.put("account", String.valueOf(accountBox.getSelectedIndex()));
				ui.put("tracking", m);
				renderTrades();
				renderSlots();
			}
		});
		accountBook.addListener(() -> Edt.run(() ->
		{
			reloadAccounts();
			renderSlots();
		}));
		sessions.addListener(() -> Edt.run(this::reloadAccounts));
		reloadAccounts();

		// ---- the stats card: one big number, then a few tidy rows (BoxLayout, because GridLayout would give hidden
		// parts a cell too and stretch every row)
		JPanel statsCard = new Theme.Round(new BorderLayout(), Theme.PANEL, true);
		statsCard.setLayout(new javax.swing.BoxLayout(statsCard, javax.swing.BoxLayout.Y_AXIS));
		statsCard.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
		periodTitle.setFont(Theme.title());
		periodTitle.setHorizontalAlignment(javax.swing.SwingConstants.CENTER);
		bigProfit.setFont(Theme.title().deriveFont(java.awt.Font.BOLD, 22f));
		bigProfit.setForeground(Theme.GOLD);
		JPanel titleBox = new JPanel(new BorderLayout());
		titleBox.setOpaque(false);
		titleBox.add(periodTitle, BorderLayout.NORTH);
		titleBox.add(bigProfit, BorderLayout.CENTER);
		statsCard.add(titleBox);
		statsCard.add(statRow("ROI", statRoi));
		statsCard.add(statRow("Flips made", statFlips));
		statsCard.add(statRow("Tax paid", statTax));
		details.setOpaque(false);
		details.setLayout(new javax.swing.BoxLayout(details, javax.swing.BoxLayout.Y_AXIS));
		JButton dash = Theme.button("Open dashboard", Theme.PANEL_2);
		dash.setToolTipText("A separate window with every flip and trade of this account, with charts");
		dash.addActionListener(e -> DashboardWindow.show(flipLog, tradeLog, selectedAccount(), accountBox.getSelectedItem() == null ? "" : String.valueOf(accountBox.getSelectedItem())));
		details.add(dash);
		statsCard.add(details);
		tidy(statsCard);
		tidy(details);

		// ---- Items | Recipes switch
		JPanel switcher = new JPanel(new GridLayout(1, 3, 3, 0));
		Theme.surface(switcher, Theme.BG);
		javax.swing.ButtonGroup views_ = new javax.swing.ButtonGroup();
		javax.swing.JToggleButton itemsBtn = new Theme.RoundToggle("Items");
		javax.swing.JToggleButton recipesBtn = new Theme.RoundToggle("Recipes");
		itemsBtn.setSelected(true);
		itemsBtn.addActionListener(e -> viewCards.show(views, "items"));
		recipesBtn.addActionListener(e -> viewCards.show(views, "recipes"));
		javax.swing.JToggleButton tradesBtn = new Theme.RoundToggle("Trades");
		tradesBtn.addActionListener(e ->
		{
			renderTrades();
			viewCards.show(views, "trades");
		});
		views_.add(itemsBtn);
		views_.add(recipesBtn);
		views_.add(tradesBtn);
		switcher.add(itemsBtn);
		switcher.add(recipesBtn);
		switcher.add(tradesBtn);

		// ---- controls for the items view
		styleCombo(filter);
		filter.setPrototypeDisplayValue("All flips");
		filter.setToolTipText("Which flips: all, still open, or finished");
		styleCombo(rangeBox);
		rangeBox.setPrototypeDisplayValue("All time");
		rangeBox.setToolTipText("Only show flips from this period");
		rangeBox.setSelectedIndex(0);   // Today first; widen it when you want older flips
		filter.addActionListener(e -> refresh(true));
		rangeBox.addActionListener(e -> showAll());
		styleCombo(sortBox);
		sortBox.setPrototypeDisplayValue("Highest profit");
		sortBox.setToolTipText("Order of the flips below");
		sortBox.addActionListener(e -> showAll());
		DashboardTab.style(searchField);
		searchField.setToolTipText("Search your flips by item name");
		searchDelay = new javax.swing.Timer(250, e -> showAll());
		searchDelay.setRepeats(false);
		searchField.getDocument().addDocumentListener(new javax.swing.event.DocumentListener()
		{
			@Override
			public void insertUpdate(javax.swing.event.DocumentEvent e)
			{
				searchDelay.restart();
			}

			@Override
			public void removeUpdate(javax.swing.event.DocumentEvent e)
			{
				searchDelay.restart();
			}

			@Override
			public void changedUpdate(javax.swing.event.DocumentEvent e)
			{
				searchDelay.restart();
			}
		});

		JPanel controls = new JPanel();
		controls.setLayout(new javax.swing.BoxLayout(controls, javax.swing.BoxLayout.Y_AXIS));
		Theme.surface(controls, Theme.BG);
		controls.add(boxed(searchField));
		JPanel pickers = new JPanel(new GridLayout(1, 2, 4, 0));
		Theme.surface(pickers, Theme.BG);
		pickers.add(rangeBox);
		pickers.add(filter);
		controls.add(boxed(pickers));
		controls.add(boxed(sortBox));

		list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
		Theme.surface(list, Theme.BG);
		slotsPanel.setLayout(new BoxLayout(slotsPanel, BoxLayout.Y_AXIS));
		Theme.surface(slotsPanel, Theme.BG);
		JPanel column = new JPanel(new BorderLayout());
		Theme.surface(column, Theme.BG);
		column.add(slotsPanel, BorderLayout.NORTH);
		column.add(list, BorderLayout.CENTER);
		board.addListener(() -> Edt.run(this::renderSlots));
		renderSlots();

		JPanel itemsView = new JPanel(new BorderLayout(0, 4));
		Theme.surface(itemsView, Theme.BG);
		JPanel itemsTop = new JPanel(new BorderLayout(0, 2));
		Theme.surface(itemsTop, Theme.BG);
		itemsTop.add(controls, BorderLayout.CENTER);
		itemsTop.add(status, BorderLayout.SOUTH);
		itemsView.add(itemsTop, BorderLayout.NORTH);
		itemsView.add(Theme.scroll(column), BorderLayout.CENTER);

		recipesPanel.setLayout(new BoxLayout(recipesPanel, BoxLayout.Y_AXIS));
		Theme.surface(recipesPanel, Theme.BG);
		JPanel recipesColumn = new JPanel(new BorderLayout());
		Theme.surface(recipesColumn, Theme.BG);
		recipesColumn.add(recipesPanel, BorderLayout.NORTH);
		renderRecipes();

		Theme.surface(views, Theme.BG);
		views.add(itemsView, "items");
		views.add(Theme.scroll(recipesColumn), "recipes");
		tradesPanel.setLayout(new BoxLayout(tradesPanel, BoxLayout.Y_AXIS));
		Theme.surface(tradesPanel, Theme.BG);
		JPanel tradesColumn = new JPanel(new BorderLayout());
		Theme.surface(tradesColumn, Theme.BG);
		tradesColumn.add(tradesPanel, BorderLayout.NORTH);
		views.add(Theme.scroll(tradesColumn), "trades");
		tradeLog.addListener(() -> Edt.run(this::renderTrades));

		JPanel top = new JPanel();
		top.setLayout(new javax.swing.BoxLayout(top, javax.swing.BoxLayout.Y_AXIS));
		Theme.surface(top, Theme.BG);
		top.add(boxed(accountBox));
		top.add(boxed(statsCard));
		top.add(boxed(switcher));
		root.add(top, BorderLayout.NORTH);
		root.add(views, BorderLayout.CENTER);
	}

	@Override
	public String title()
	{
		return "Tracking";
	}

	@Override
	public JComponent view()
	{
		return root;
	}

	@Override
	public void refresh(boolean force)
	{
		board.refreshPrices(force);
		if (inFlight || (!force && System.currentTimeMillis() - loadedAtMs < 20_000))
		{
			return;
		}
		inFlight = true;
		status.setText("Loading...");
		String[] statuses = {"all", "open", "closed"};
		Map<String, String> q = new LinkedHashMap<>();
		q.put("status", statuses[Math.max(0, filter.getSelectedIndex())]);
		q.put("limit", "300");
		api.get(PATH, q, "", TrackingPage.class, r -> Edt.run(() -> onResult(r)));
	}

	private void onResult(ApiResult<TrackingPage> r)
	{
		inFlight = false;
		if (!r.isOk())
		{
			status.setForeground(Theme.WARN);
			status.setText(r.getMessage().isEmpty() ? "Could not load flips" : r.getMessage());
			return;
		}
		loadedAtMs = System.currentTimeMillis();
		lastRows = new java.util.ArrayList<>(r.getValue().getRows());
		lastSummary = r.getValue().getSummary();
		showAll();
	}

	/** Re-draw everything that depends on the search, period and order (no new request needed). */
	private void showAll()
	{
		renderServerList();
		renderSlots();
	}

	private String searchText()
	{
		return searchField.getText() == null ? "" : searchField.getText().trim().toLowerCase();
	}

	/** Order for the item rows; index matches SORTS. */
	static Comparator<ItemFlips> rowOrder(int sort)
	{
		switch (sort)
		{
			case 1:
				return Comparator.comparingLong((ItemFlips f) -> f.ts);
			case 2:
				return Comparator.comparingLong((ItemFlips f) -> f.profit).reversed();
			case 3:
				return Comparator.comparingLong((ItemFlips f) -> f.profit);
			case 4:
				return Comparator.comparing(f -> f.name == null ? "" : f.name.toLowerCase());
			default:
				return Comparator.comparingLong((ItemFlips f) -> f.ts).reversed();
		}
	}

	private void renderServerList()
	{
		long now = System.currentTimeMillis() / 1000;
		int rangeIdx = rangeBox.getSelectedIndex();
		String needle = searchText();
		java.util.List<FlipRow> shown = new java.util.ArrayList<>();
		for (FlipRow f : lastRows)
		{
			boolean nameOk = needle.isEmpty() || (f.getName() != null && f.getName().toLowerCase().contains(needle));
			// a bought input that went into a recipe you already sold is not an open position any more
			if (f.isOpen() && recipeBook.usedUp(f.getItemId()))
			{
				continue;
			}
			if (nameOk && TimeRange.contains(rangeIdx, f.getTs(), now))
			{
				shown.add(f);
			}
		}

		// The server totals only cover rows the server has. Add up what is shown, plus flips RuneLite saw
		// that are not on the account yet, so the number matches the Trades and Item views.
		long profit = 0;
		int closed = 0;
		int open = 0;
		double roi = 0;
		int counted = 0;
		for (FlipRow f : shown)
		{
			if (f.isOpen())
			{
				open++;
			}
			else
			{
				closed++;
				profit += f.getEstProfit();
				roi += f.getRoiPct();
				counted++;
			}
		}
		long localTax = 0;
		for (FlipLog.Flip f : flipLog.recent(100000, selectedAccount(), TimeRange.since(rangeIdx, now)))
		{
			String nm = flipLog.name(f.itemId);
			if ((!needle.isEmpty() && (nm == null || !nm.toLowerCase().contains(needle))) || onServer(f))
			{
				continue;
			}
			closed++;
			profit += f.profit;
			localTax += Math.max(0, f.qty * (f.sell - f.buy) - f.profit);
		}
		roi = counted == 0 ? 0 : roi / counted;
		long tax = 0;
		for (FlipRow f : shown)
		{
			if (!f.isOpen())
			{
				tax += Math.max(0, f.getQty() * (f.getSell() - f.getBuy() - f.getProfitUnit()));
			}
		}
		String who = TimeRange.LABELS[Math.max(0, rangeIdx)] + (needle.isEmpty() ? "" : " · search");
		periodTitle.setText("Total profit · " + who);
		bigProfit.setText(profit == 0 ? "0 gp" : Fmt.signedGp(profit) + " gp");
		bigProfit.setForeground(profit == 0 ? Theme.GOLD : Cards.profitColor(profit));
		statRoi.setText(Fmt.pct(roi));
		statRoi.setForeground(roi == 0 ? Theme.TEXT : roi > 0 ? Theme.OK : Theme.BAD);
		statFlips.setText(closed + (open > 0 ? " (+" + open + " open)" : ""));
		statTax.setText(Fmt.gp(tax + localTax) + " gp");
		status.setForeground(Theme.MUTED);
		status.setText(shown.isEmpty() ? (lastRows.isEmpty()
			? "No flips yet. Trades you make will appear here." : "No flips match.") : " ");

		list.removeAll();
		List<ItemFlips> perItem = ItemFlips.of(shown);
		perItem.sort(rowOrder(Math.max(0, sortBox.getSelectedIndex())));
		for (ItemFlips f : perItem)
		{
			list.add(card(f, now));
		}
		list.revalidate();
		list.repaint();
	}

	/** Left-align every row and stop buttons and pickers growing taller than they need to be. */
	private static void tidy(JPanel box)
	{
		for (java.awt.Component c : box.getComponents())
		{
			if (c instanceof JComponent)
			{
				JComponent jc = (JComponent) c;
				jc.setAlignmentX(0f);
				if (jc instanceof JComboBox || jc instanceof JButton)
				{
					jc.setMaximumSize(new java.awt.Dimension(Integer.MAX_VALUE, jc.getPreferredSize().height));
				}
			}
		}
	}

	private static void styleCombo(JComboBox<String> c)
	{
		c.setBackground(Theme.INPUT);
		c.setForeground(Theme.TEXT);
		c.setFont(Theme.body());
		c.setMinimumSize(new java.awt.Dimension(40, 0));
	}

	/** Full-width row with a little space under it. */
	private static JComponent boxed(JComponent c)
	{
		JPanel p = new JPanel(new BorderLayout());
		Theme.surface(p, Theme.BG);
		p.setBorder(BorderFactory.createEmptyBorder(0, 0, 3, 0));
		p.add(c, BorderLayout.CENTER);
		p.setAlignmentX(0f);
		return p;
	}

	private JPanel card(ItemFlips f, long now)
	{
		boolean open = f.isOpen();
		String name = f.name == null || f.name.isEmpty() ? "Item " + f.itemId : f.name;
		JLabel badge = open ? Cards.text("Open", Theme.ACCENT) : Cards.text(Fmt.signedGp(f.profit), Cards.profitColor(f.profit));
		JLabel left = Cards.text(f.progress(liveRest(f.itemId, false), liveRest(f.itemId, true)), Theme.MUTED);
		JLabel right = open ? Cards.text(Fmt.ago(f.ts, now), Theme.MUTED)
			: Cards.text(Fmt.pct(f.roiPct()) + " " + Fmt.ago(f.ts, now), Cards.profitColor(f.profit));
		JLabel third = Cards.text("Buy " + Fmt.exact(f.buyEach()) + (open ? "" : " / Sell " + Fmt.exact(f.sellEach())), Theme.MUTED);
		String tip = "<html>" + ConnectPanel.escape(name)
			+ (open ? "<br>Not sold yet" : "<br>Profit each: " + Fmt.signedExact(f.profit / Math.max(1, f.soldQty)))
			+ (f.sales > 1 ? "<br>" + f.sales + " sales added up, prices are averages" : "")
			+ "<br>Profit is after 2% GE tax<br>click for stats</html>";
		return Cards.itemCard3(items, f.itemId, name, badge, left, right, third, tip);
	}

	/** Items that live offers for this item still have to buy or sell. */
	private long liveRest(int itemId, boolean buy)
	{
		GrandExchangeOfferState wanted = buy ? GrandExchangeOfferState.BUYING : GrandExchangeOfferState.SELLING;
		long rest = 0;
		for (int i = 0; i < SlotBoard.SLOTS; i++)
		{
			OfferSnapshot o = board.get(i);
			if (o != null && o.getItemId() == itemId && o.getState() == wanted)
			{
				rest += Math.max(0, o.getTotalQuantity() - o.getQuantitySold());
			}
		}
		return rest;
	}

	/** The items in your 8 GE slots right now, with current Ryurex prices. */
	private void renderSlots()
	{
		slotsPanel.removeAll();
		boolean any = false;
		boolean slotHead = false;
		for (int i = 0; i < SlotBoard.SLOTS; i++)
		{
			OfferSnapshot o = board.get(i);
			if (o == null)
			{
				continue;
			}
			if (!slotHead)
			{
				slotHead = true;
				JLabel head = Cards.text("Live GE slots", Theme.GOLD);
				head.setBorder(BorderFactory.createEmptyBorder(2, 2, 2, 2));
				slotsPanel.add(head);
				any = true;
			}
			slotsPanel.add(slotCard(i, o));
		}
		long nowS = System.currentTimeMillis() / 1000;
		long localSince = TimeRange.since(rangeBox.getSelectedIndex(), nowS);
		String needle = searchText();
		java.util.List<FlipLog.Flip> pool = flipLog.recent(300, selectedAccount(), localSince);
		learnNames(pool);
		java.util.List<FlipLog.Flip> local = new java.util.ArrayList<>();
		for (FlipLog.Flip f : pool)
		{
			String nm = flipLog.name(f.itemId);
			boolean nameOk = needle.isEmpty() || (nm != null && nm.toLowerCase().contains(needle));
			if (nameOk && !onServer(f))
			{
				local.add(f);
			}
		}
		Map<ItemFlips, List<FlipLog.Flip>> parts = new HashMap<>();
		List<ItemFlips> perItem = new ArrayList<>();
		for (List<FlipLog.Flip> group : ItemFlips.group(local))
		{
			ItemFlips sum = ItemFlips.sum(group);
			sum.name = flipLog.name(sum.itemId);
			parts.put(sum, group);
			perItem.add(sum);
		}
		perItem.sort(rowOrder(Math.max(0, sortBox.getSelectedIndex())));
		int localTotal = perItem.size();
		if (!local.isEmpty())
		{
			JLabel head = Cards.text("Seen by RuneLite, not on your account yet (" + localTotal + ")", Theme.GOLD);
			head.setToolTipText("Press Sync now in the footer to upload these");
			head.setBorder(BorderFactory.createEmptyBorder(4, 2, 2, 2));
			slotsPanel.add(head);
			for (ItemFlips f : perItem.subList(0, Math.min(15, localTotal)))
			{
				// a single flip keeps its own card, with right-click delete
				List<FlipLog.Flip> group = parts.get(f);
				slotsPanel.add(group.size() == 1 ? localFlipCard(group.get(0), nowS) : card(f, nowS));
			}
			any = true;
		}
		if (any)
		{
			JLabel head = Cards.text("Your flips", Theme.GOLD);
			head.setBorder(BorderFactory.createEmptyBorder(4, 2, 2, 2));
			slotsPanel.add(head);
		}
		slotsPanel.revalidate();
		slotsPanel.repaint();
	}

	private boolean namesAsked;

	/** Flips only store item ids; ask the server once for the names of any we have not seen. */
	private void learnNames(java.util.List<FlipLog.Flip> flips)
	{
		StringBuilder ids = new StringBuilder();
		for (FlipLog.Flip f : flips)
		{
			if (!flipLog.knowsName(f.itemId))
			{
				ids.append(ids.length() == 0 ? "" : ",").append(f.itemId);
			}
		}
		if (ids.length() == 0 || namesAsked)
		{
			return;
		}
		namesAsked = true;
		Map<String, String> q = new LinkedHashMap<>();
		q.put("ids", ids.toString());
		q.put("limit", "50");
		api.get("api/v1/plugin/market", q, "", com.ryurex.flipper.api.MarketPage.class, r ->
		{
			if (r.isOk())
			{
				for (MarketRow m : r.getValue().getRows())
				{
					flipLog.learn(m.getId(), m.getName());
				}
				// anything the server did not know stops being asked about
				for (FlipLog.Flip f : flips)
				{
					if (!flipLog.knowsName(f.itemId))
					{
						flipLog.learn(f.itemId, "Item " + f.itemId);
					}
				}
				Edt.run(() ->
				{
					namesAsked = false;
					renderSlots();
				});
			}
		});
	}

	private JPanel localFlipCard(FlipLog.Flip f, long now)
	{
		return Cards.flipCard(items, flipLog, accountBook, f, now);
	}

	/** One label on the left, its value on the right, for the stats card. */
	private static JComponent statRow(String label, JLabel value)
	{
		JPanel row = new JPanel(new BorderLayout(6, 0));
		row.setOpaque(false);
		JLabel l = Cards.text(label, Theme.MUTED);
		value.setHorizontalAlignment(javax.swing.SwingConstants.RIGHT);
		row.add(l, BorderLayout.WEST);
		row.add(value, BorderLayout.CENTER);
		return row;
	}

	/** Every buy and sell the plugin has seen for the chosen account, newest first, with what was bought and sold in total. */
	private void renderTrades()
	{
		tradesPanel.removeAll();
		java.util.List<com.ryurex.flipper.tracking.TradeLog.Trade> list = tradeLog.all(selectedAccount(), 300);
		if (list.isEmpty())
		{
			JLabel none = Cards.text(Cards.wrap("No trades yet. Every buy and sell you make in the Grand Exchange shows up here. "
				+ "Settings > Trade history can add older ones from RuneLite's own history."), Theme.MUTED);
			none.setBorder(BorderFactory.createEmptyBorder(6, 4, 6, 4));
			tradesPanel.add(none);
		}
		else
		{
			long bought = 0;
			long sold = 0;
			for (com.ryurex.flipper.tracking.TradeLog.Trade t : list)
			{
				if (t.buy)
				{
					bought += t.price * t.qty;
				}
				else
				{
					sold += t.price * t.qty;
				}
			}
			long profit = 0;
			for (FlipLog.Flip f : flipLog.recent(100_000, selectedAccount()))
			{
				profit += f.profit;
			}
			JLabel head = Cards.text(list.size() + " trades · profit from flips " + Fmt.signedExact(profit), Cards.profitColor(profit));
			head.setFont(Theme.title());
			head.setBorder(BorderFactory.createEmptyBorder(4, 2, 0, 2));
			tradesPanel.add(head);
			JLabel sub = Cards.text("Bought " + Fmt.exact(bought) + " · Sold " + Fmt.exact(sold), Theme.MUTED);
			sub.setBorder(BorderFactory.createEmptyBorder(0, 2, 4, 2));
			tradesPanel.add(sub);
			long now = System.currentTimeMillis() / 1000;
			JPanel mode = new JPanel(new GridLayout(1, 2, 3, 0));
			mode.setOpaque(false);
			mode.setAlignmentX(0f);
			mode.setMaximumSize(new java.awt.Dimension(Integer.MAX_VALUE, 26));
			mode.setBorder(BorderFactory.createEmptyBorder(0, 0, 4, 0));
			javax.swing.JToggleButton perItem = new Theme.RoundToggle("Per item");
			javax.swing.JToggleButton every = new Theme.RoundToggle("Every trade");
			javax.swing.ButtonGroup bg = new javax.swing.ButtonGroup();
			bg.add(perItem);
			bg.add(every);
			perItem.setSelected(groupTrades);
			every.setSelected(!groupTrades);
			perItem.addActionListener(e ->
			{
				groupTrades = true;
				renderTrades();
			});
			every.addActionListener(e ->
			{
				groupTrades = false;
				renderTrades();
			});
			mode.add(perItem);
			mode.add(every);
			tradesPanel.add(mode);
			if (groupTrades)
			{
				renderGroupedTrades(list, now);
				tradesPanel.revalidate();
				tradesPanel.repaint();
				return;
			}
			for (com.ryurex.flipper.tracking.TradeLog.Trade t : list)
			{
				String name = flipLog.name(t.itemId);
				if (name == null || name.isEmpty())
				{
					name = "Item " + t.itemId;
				}
				JLabel badge = Cards.text((t.buy ? "Buy" : "Sell") + (t.manual ? " · Manual" : ""), t.buy ? Theme.OK : Theme.BAD);
				JLabel left = Cards.text(Fmt.exact(t.qty) + " items", Theme.MUTED);
				JLabel right = Cards.text(Fmt.ago(t.ts, now), Theme.MUTED);
				JLabel third = Cards.text(Fmt.exact(t.price) + " each · " + Fmt.exact(t.price * t.qty) + " total", Theme.MUTED);
				JPanel c = Cards.itemCard3(items, t.itemId, name, badge, left, right, third,
					"<html>" + ConnectPanel.escape(name) + "<br>Click for stats</html>");
				c.setAlignmentX(0f);
				tradesPanel.add(c);
				addRecipeLine(t, 0);
			}
		}
		tradesPanel.revalidate();
		tradesPanel.repaint();
	}

	/** One card per item: what was bought and sold in total, with the single trades behind a Show trades button. */
	private void renderGroupedTrades(java.util.List<com.ryurex.flipper.tracking.TradeLog.Trade> list, long now)
	{
		java.util.Map<Integer, java.util.List<com.ryurex.flipper.tracking.TradeLog.Trade>> byItem = new LinkedHashMap<>();
		for (com.ryurex.flipper.tracking.TradeLog.Trade t : list)
		{
			byItem.computeIfAbsent(t.itemId, k -> new java.util.ArrayList<>()).add(t);
		}
		for (Map.Entry<Integer, java.util.List<com.ryurex.flipper.tracking.TradeLog.Trade>> en : byItem.entrySet())
		{
			int id = en.getKey();
			long buyQty = 0;
			long buyGp = 0;
			long sellQty = 0;
			long sellGp = 0;
			long newest = 0;
			for (com.ryurex.flipper.tracking.TradeLog.Trade t : en.getValue())
			{
				newest = Math.max(newest, t.ts);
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
			String name = flipLog.name(id);
			if (name == null || name.isEmpty())
			{
				name = "Item " + id;
			}
			boolean open = openGroups.contains(id);
			JLabel badge = Cards.text(en.getValue().size() + (open ? " trades, click to fold" : " trades"), Theme.MUTED);
			JLabel left = Cards.text("Bought " + Fmt.exact(buyQty) + " · Sold " + Fmt.exact(sellQty), Theme.TEXT);
			JLabel right = Cards.text(Fmt.ago(newest, now), Theme.MUTED);
			JLabel third = Cards.text("Spent " + Fmt.exact(buyGp) + " · Received " + Fmt.exact(sellGp), Theme.MUTED);
			JPanel c = Cards.itemCard(items, id, name, badge, left, right, third,
				"<html>" + ConnectPanel.escape(name) + "<br>Click to show or fold its trades</html>", () ->
				{
					if (!openGroups.remove(id))
					{
						openGroups.add(id);
					}
					renderTrades();
				});
			c.setAlignmentX(0f);
			c.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createEmptyBorder(0, 0, 3, 0), c.getBorder()));
			tradesPanel.add(c);
			if (open)
			{
				addItemStats(id, name, en.getValue(), buyQty, buyGp, sellQty, sellGp, now);
			}
		}
	}

	private static final int PAGE = 10;
	/** Per item: which history tab is open ("offers" or "flips") and which page. */
	private final Map<Integer, String> itemTab = new java.util.HashMap<>();
	private final Map<Integer, Integer> itemPage = new java.util.HashMap<>();

	/**
	 * The open per-item card: totals (like Flipping Utilities' item view) and the trade history with an Offers tab
	 * (every buy and sell offer) and a Flips tab (each flip with its profit), ten per page, each with a delete button.
	 */
	private void addItemStats(int id, String name, java.util.List<com.ryurex.flipper.tracking.TradeLog.Trade> trades,
		long buyQty, long buyGp, long sellQty, long sellGp, long now)
	{
		java.util.List<FlipLog.Flip> flips = new java.util.ArrayList<>();
		for (FlipLog.Flip f : flipLog.recent(100_000, selectedAccount()))
		{
			if (f.itemId == id)
			{
				flips.add(f);
			}
		}
		long profit = 0;
		long flipped = 0;
		long cost = 0;
		for (FlipLog.Flip f : flips)
		{
			profit += f.profit;
			flipped += f.qty;
			cost += f.buy * f.qty;
		}
		JPanel box = new Theme.Round(new BorderLayout(), Theme.PANEL, true);
		box.setLayout(new BoxLayout(box, BoxLayout.Y_AXIS));
		box.setBorder(BorderFactory.createEmptyBorder(4, 8, 6, 8));
		box.setAlignmentX(0f);
		box.add(statLine("Total profit", Fmt.signedExact(profit), Cards.profitColor(profit)));
		box.add(statLine("Avg profit each", flipped > 0 ? Fmt.signedExact(profit / flipped) : "-", Cards.profitColor(profit)));
		box.add(statLine("Avg ROI", cost > 0 ? Fmt.pct(profit * 100.0 / cost) : "-", Cards.profitColor(profit)));
		box.add(statLine("Quantity flipped", Fmt.exact(flipped), Theme.TEXT));
		box.add(statLine("Quantity bought", Fmt.exact(buyQty), Theme.TEXT));
		box.add(statLine("Quantity sold", Fmt.exact(sellQty), Theme.TEXT));
		box.add(statLine("Avg buy price", buyQty > 0 ? Fmt.exact(buyGp / buyQty) : "-", Theme.TEXT));
		box.add(statLine("Avg sell price", sellQty > 0 ? Fmt.exact(sellGp / sellQty) : "-", Theme.TEXT));

		String tab = itemTab.getOrDefault(id, "offers");
		JPanel tabs = new JPanel(new GridLayout(1, 2, 3, 0));
		tabs.setOpaque(false);
		tabs.setAlignmentX(0f);
		tabs.setMaximumSize(new java.awt.Dimension(Integer.MAX_VALUE, 26));
		tabs.setBorder(BorderFactory.createEmptyBorder(6, 0, 4, 0));
		javax.swing.JToggleButton offersBtn = new Theme.RoundToggle("Offers (" + trades.size() + ")");
		javax.swing.JToggleButton flipsBtn = new Theme.RoundToggle("Flips (" + flips.size() + ")");
		offersBtn.setSelected("offers".equals(tab));
		flipsBtn.setSelected("flips".equals(tab));
		offersBtn.addActionListener(e ->
		{
			itemTab.put(id, "offers");
			itemPage.put(id, 0);
			renderTrades();
		});
		flipsBtn.addActionListener(e ->
		{
			itemTab.put(id, "flips");
			itemPage.put(id, 0);
			renderTrades();
		});
		tabs.add(offersBtn);
		tabs.add(flipsBtn);
		box.add(tabs);

		int total = "offers".equals(tab) ? trades.size() : flips.size();
		int pages = Math.max(1, (total + PAGE - 1) / PAGE);
		int page = Math.min(itemPage.getOrDefault(id, 0), pages - 1);
		int from = page * PAGE;
		int to = Math.min(total, from + PAGE);
		tidy(box);
		box.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createEmptyBorder(0, 14, 3, 0), box.getBorder()));
		tradesPanel.add(box);
		for (int i = from; i < to; i++)
		{
			if ("offers".equals(tab))
			{
				com.ryurex.flipper.tracking.TradeLog.Trade t = trades.get(i);
				JLabel badge = Cards.text(Fmt.exact(t.qty) + (t.buy ? " Bought" : " Sold") + (t.manual ? " · Manual" : "") + " (" + Fmt.ago(t.ts, now) + ")", t.buy ? Theme.OK : Theme.BAD);
				JLabel left = Cards.text(Fmt.exact(t.price) + " each", Theme.MUTED);
				JLabel right = Cards.text(Fmt.exact(t.price * t.qty) + " total", Theme.MUTED);
				addHistoryRow(Cards.itemCard3(items, t.itemId, name, badge, left, right, Cards.text(" ", Theme.MUTED), name),
					"Delete this offer from the plugin's trade log", () -> tradeLog.delete(t));
				addRecipeLine(t, 14);
			}
			else
			{
				FlipLog.Flip f = flips.get(i);
				addHistoryRow(Cards.flipCard(items, flipLog, accountBook, f, now), "Delete this flip", () ->
				{
					flipLog.delete(f);
					renderTrades();
				});
			}
		}
		if (pages > 1)
		{
			JPanel nav = new JPanel(new BorderLayout());
			nav.setOpaque(false);
			nav.setAlignmentX(0f);
			nav.setMaximumSize(new java.awt.Dimension(Integer.MAX_VALUE, 26));
			nav.setBorder(BorderFactory.createEmptyBorder(0, 14, 4, 0));
			JButton prev = Theme.button("<", Theme.PANEL_2);
			JButton next = Theme.button(">", Theme.PANEL_2);
			prev.setEnabled(page > 0);
			next.setEnabled(page < pages - 1);
			prev.addActionListener(e ->
			{
				itemPage.put(id, page - 1);
				renderTrades();
			});
			next.addActionListener(e ->
			{
				itemPage.put(id, page + 1);
				renderTrades();
			});
			nav.add(prev, BorderLayout.WEST);
			nav.add(Cards.text("Page " + (page + 1) + " of " + pages, Theme.MUTED), BorderLayout.CENTER);
			((JLabel) nav.getComponent(1)).setHorizontalAlignment(javax.swing.SwingConstants.CENTER);
			nav.add(next, BorderLayout.EAST);
			tradesPanel.add(nav);
		}
	}

	private static JComponent statLine(String label, String value, java.awt.Color color)
	{
		JPanel p = new JPanel(new BorderLayout());
		p.setOpaque(false);
		p.add(Cards.text(label, Theme.MUTED), BorderLayout.WEST);
		p.add(Cards.text(value, color), BorderLayout.EAST);
		p.setAlignmentX(0f);
		p.setMaximumSize(new java.awt.Dimension(Integer.MAX_VALUE, p.getPreferredSize().height));
		return p;
	}

	/** A history card with a small delete button on its right. */
	private void addHistoryRow(JPanel card, String tip, Runnable delete)
	{
		JPanel row = new JPanel(new BorderLayout(3, 0));
		row.setOpaque(false);
		row.setAlignmentX(0f);
		row.setBorder(BorderFactory.createEmptyBorder(0, 14, 3, 0));
		row.add(card, BorderLayout.CENTER);
		JButton del = Theme.button("x", Theme.PANEL_2);
		del.setToolTipText(tip);
		del.addActionListener(e -> delete.run());
		row.add(del, BorderLayout.EAST);
		row.setMaximumSize(new java.awt.Dimension(Integer.MAX_VALUE, row.getPreferredSize().height));
		tradesPanel.add(row);
	}

	/**
	 * Under a trade: "Recipe flip +" on a sell offer that a recipe makes, and how much of a buy offer went into
	 * recipe flips ("Fully consumed" when all of it did).
	 */
	private void addRecipeLine(com.ryurex.flipper.tracking.TradeLog.Trade t, int indent)
	{
		com.ryurex.flipper.tracking.RecipeFlipLog rf = recipeBook.recipeFlips();
		int used = rf.used(com.ryurex.flipper.tracking.RecipeFlipLog.key(t));
		JComponent line = null;
		if (t.buy && used > 0)
		{
			line = Cards.text(used >= t.qty ? "Fully consumed in recipe flips" : used + "/" + t.qty + " used in recipe flips", Theme.MUTED);
		}
		else if (!t.buy && RecipeCombineWindow.offered(recipeBook, t))
		{
			JButton b = Theme.button(used >= t.qty ? "Recipe flip + (all " + t.qty + " combined)" : "Recipe flip +", Theme.PANEL_2);
			b.setEnabled(used < t.qty);
			b.setToolTipText("Join this sale with the buys of the recipe's inputs, so it counts as one recipe flip");
			b.addActionListener(e -> RecipeCombineWindow.show(recipeBook, tradeLog, flipLog, t));
			b.setMaximumSize(new java.awt.Dimension(Integer.MAX_VALUE, b.getPreferredSize().height));
			line = b;
		}
		if (line == null && !t.buy && !flipLog.hasFlipNear(t.account, t.itemId, t.ts))
		{
			JButton b = Theme.button("Mark as flip", Theme.PANEL_2);
			b.setToolTipText("This sale has no flip yet: say what you paid for each and it becomes a flip (tagged Manual)");
			b.addActionListener(e -> MarkFlipWindow.show(tradeLog, flipLog, t));
			b.setMaximumSize(new java.awt.Dimension(Integer.MAX_VALUE, b.getPreferredSize().height));
			line = b;
		}
		if (line == null)
		{
			return;
		}
		line.setAlignmentX(0f);
		line.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createEmptyBorder(0, indent, 4, 0), line.getBorder()));
		tradesPanel.add(line);
	}

	/** The Recipes view: a total, then one card per followed recipe with its inputs and outputs under a toggle. */
	private void renderRecipes()
	{
		recipesPanel.removeAll();
		JButton manager = Theme.button("Custom Recipe Manager", Theme.PANEL_2);
		manager.setToolTipText("Add, edit or delete your own recipes; Recipe flip + offers them too");
		manager.addActionListener(e -> RecipeManagerWindow.show(recipeBook, api, ui));
		manager.setAlignmentX(0f);
		manager.setMaximumSize(new java.awt.Dimension(Integer.MAX_VALUE, manager.getPreferredSize().height));
		recipesPanel.add(manager);
		java.util.List<RecipeBook.Recipe> rec = recipeBook.snapshot();
		if (rec.isEmpty())
		{
			JLabel none = Cards.text(Cards.wrap("No recipes yet. When you buy the inputs of a recipe and sell its output in the Grand Exchange, it is added "
				+ "here on its own and every buy and sell of its items is added up from your own fills."),
				Theme.MUTED);
			none.setBorder(BorderFactory.createEmptyBorder(6, 4, 6, 4));
			recipesPanel.add(none);
		}
		else
		{
			long net = 0;
			long spent = 0;
			for (RecipeBook.Recipe r : rec)
			{
				net += r.net();
				spent += r.spent;
			}
			// summary card: title on its own line, then net and ROI as label / value rows (no wrapping in a narrow panel)
			JPanel head = new Theme.Round(new BorderLayout(), Theme.PANEL, true);
			head.setLayout(new BoxLayout(head, BoxLayout.Y_AXIS));
			head.setBorder(BorderFactory.createEmptyBorder(5, 7, 5, 7));
			JLabel title = Cards.text("Recipes (" + rec.size() + " followed)", Theme.GOLD);
			title.setFont(Theme.title());
			head.add(title);
			head.add(row("Net", Fmt.signedExact(net) + " gp", Cards.profitColor(net)));
			if (spent > 0)
			{
				head.add(row("ROI", Fmt.pct(net * 100.0 / spent), Cards.profitColor(net)));
			}
			tidy(head);
			head.setAlignmentX(0f);
			JPanel gap = new JPanel(new BorderLayout());
			gap.setOpaque(false);
			gap.setBorder(BorderFactory.createEmptyBorder(4, 0, 4, 0));
			gap.add(head);
			gap.setAlignmentX(0f);
			recipesPanel.add(gap);
			for (RecipeBook.Recipe r : rec)
			{
				JPanel c = recipeCard(r);
				c.setAlignmentX(0f);
				recipesPanel.add(c);
			}
		}
		recipesPanel.revalidate();
		recipesPanel.repaint();
	}

	private JPanel recipeCard(RecipeBook.Recipe r)
	{
		RecipeBook.Part out = r.outputs.isEmpty() ? null : r.outputs.get(0);
		JLabel badge = Cards.text(Fmt.signedGp(r.net()), Cards.profitColor(r.net()));
		long avgIn = r.boughtIn > 0 ? r.spent / r.boughtIn : 0;
		long avgOut = r.soldOut > 0 ? r.received / r.soldOut : 0;
		JLabel left = Cards.text(avgIn > 0 ? "In " + Fmt.exact(avgIn) : "Nothing bought yet", Theme.MUTED);
		JLabel right = Cards.text(avgOut > 0 ? "Out " + Fmt.exact(avgOut) : "Nothing sold yet", Theme.MUTED);
		String marginText = "";
		if (avgIn > 0 && avgOut > 0)
		{
			long each = avgOut - avgIn;
			marginText = "Margin " + Fmt.signedExact(each) + " each · " + Fmt.pct(each * 100.0 / avgIn);
		}
		JLabel third = Cards.text(marginText.isEmpty() ? " " : marginText, Cards.profitColor(avgOut - avgIn));
		String tip = "<html>" + ConnectPanel.escape(r.label)
			+ "<br>Bought " + Fmt.exact(r.boughtIn) + " for " + Fmt.exact(r.spent)
			+ "<br>Sold " + Fmt.exact(r.soldOut) + " for " + Fmt.exact(r.received) + " (after 2% tax)"
			+ "<br>Net is cash in minus cash out, so stock you still hold counts as a cost"
			+ "<br>Right-click to stop tracking</html>";
		JPanel header = Cards.itemCard3(items, out == null ? 0 : out.id, r.label, badge, left, right, third, tip);
		JPopupMenu menu = new JPopupMenu();
		JMenuItem stop = new JMenuItem("Stop tracking " + r.label);
		stop.addActionListener(e -> recipeBook.untrack(r.key));
		menu.add(stop);
		header.setComponentPopupMenu(menu);
		for (java.awt.Component c : header.getComponents())
		{
			if (c instanceof JComponent)
			{
				((JComponent) c).setInheritsPopupMenu(true);
			}
		}

		JPanel box = new JPanel();
		box.setLayout(new BoxLayout(box, BoxLayout.Y_AXIS));
		Theme.surface(box, Theme.BG);
		box.setBorder(BorderFactory.createEmptyBorder(0, 0, 4, 0));
		header.setAlignmentX(0f);
		box.add(header);

		boolean open = openRecipes.contains(r.key);
		JButton toggle = Theme.button(open ? "Hide details" : "Show details", Theme.PANEL_2);
		toggle.setAlignmentX(0f);
		toggle.setMaximumSize(new java.awt.Dimension(Integer.MAX_VALUE, toggle.getPreferredSize().height));
		toggle.addActionListener(e ->
		{
			if (!openRecipes.remove(r.key))
			{
				openRecipes.add(r.key);
			}
			renderRecipes();
		});
		box.add(toggle);
		if (open)
		{
			JPanel d = new Theme.Round(new BorderLayout(), Theme.PANEL, true);
			d.setLayout(new BoxLayout(d, BoxLayout.Y_AXIS));
			d.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
			d.setAlignmentX(0f);
			// label left, amount right, so the numbers line up
			d.add(section("Inputs"));
			for (RecipeBook.Part p : r.inputs)
			{
				d.add(row(Math.max(1, p.qty) + " x " + p.name, "", Theme.TEXT));
			}
			d.add(row("Bought " + Fmt.exact(r.boughtIn), r.boughtIn > 0 ? Fmt.exact(r.spent / r.boughtIn) + " ea" : "-", Theme.MUTED));
			d.add(section("Outputs"));
			for (RecipeBook.Part p : r.outputs)
			{
				d.add(row(Math.max(1, p.qty) + " x " + p.name, "", Theme.TEXT));
			}
			d.add(row("Sold " + Fmt.exact(r.soldOut), r.soldOut > 0 ? Fmt.exact(r.received / r.soldOut) + " ea" : "-", Theme.MUTED));
			d.add(section("Result"));
			long runs = r.runsSold();
			d.add(row("Net", Fmt.signedExact(r.net()) + (r.spent > 0 ? " (" + Fmt.pct(r.net() * 100.0 / r.spent) + ")" : ""), Cards.profitColor(r.net())));
			if (runs > 0)
			{
				d.add(row("Per run (" + runs + ")", Fmt.signedExact(r.net() / runs), Cards.profitColor(r.net())));
			}
			tidy(d);
			box.add(d);
			addRecipeFlips(box, r);
		}
		return box;
	}

	/** The recipe flips you combined for one recipe, newest first, each with its inputs and outputs and a delete button. */
	private void addRecipeFlips(JPanel box, RecipeBook.Recipe r)
	{
		java.util.List<com.ryurex.flipper.tracking.RecipeFlipLog.Flip> mine = new java.util.ArrayList<>();
		for (com.ryurex.flipper.tracking.RecipeFlipLog.Flip f : recipeBook.recipeFlips().all(selectedAccount()))
		{
			if (f.recipeKey.equals(r.key))
			{
				mine.add(f);
			}
		}
		if (mine.isEmpty())
		{
			return;
		}
		long total = 0;
		long cost = 0;
		long made = 0;
		for (com.ryurex.flipper.tracking.RecipeFlipLog.Flip f : mine)
		{
			total += f.profit();
			cost += f.cost();
			made += f.outputQty();
		}
		JPanel sum = new Theme.Round(new BorderLayout(), Theme.PANEL, true);
		sum.setLayout(new BoxLayout(sum, BoxLayout.Y_AXIS));
		sum.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
		sum.setAlignmentX(0f);
		sum.add(section("Recipe flips (" + mine.size() + ")"));
		sum.add(row("Total profit", Fmt.signedExact(total), Cards.profitColor(total)));
		sum.add(row("Avg profit each", made > 0 ? Fmt.signedExact(total / made) : "-", Theme.MUTED));
		sum.add(row("Avg ROI", cost > 0 ? Fmt.pct(total * 100.0 / cost) : "-", Theme.MUTED));
		sum.add(row("Made", Fmt.exact(made), Theme.MUTED));
		long now = System.currentTimeMillis() / 1000;
		int pages = Math.max(1, (mine.size() + RECIPE_PAGE - 1) / RECIPE_PAGE);
		int page = Math.min(recipePage.getOrDefault(r.key, 0), pages - 1);
		for (com.ryurex.flipper.tracking.RecipeFlipLog.Flip f : mine.subList(page * RECIPE_PAGE, Math.min(mine.size(), (page + 1) * RECIPE_PAGE)))
		{
			int q = Math.max(1, f.outputQty());
			// one small card per recipe flip: when and profit on top, inputs and outputs with their price, delete at the bottom
			JPanel fc = new Theme.Round(new BorderLayout(), Theme.PANEL_2, true);
			fc.setLayout(new BoxLayout(fc, BoxLayout.Y_AXIS));
			fc.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
			fc.add(row(f.outputQty() + "x · " + Fmt.ago(f.ts, now), Fmt.signedExact(f.profit()), Cards.profitColor(f.profit())));
			fc.add(row("", Fmt.signedExact(f.profit() / q) + " ea", Cards.profitColor(f.profit())));
			for (com.ryurex.flipper.tracking.RecipeFlipLog.Use u : f.inputs)
			{
				fc.add(row("In " + Fmt.exact(u.qty) + " x " + itemName(u.itemId), Fmt.exact(u.price), Theme.MUTED));
			}
			for (com.ryurex.flipper.tracking.RecipeFlipLog.Use u : f.outputs)
			{
				fc.add(row("Out " + Fmt.exact(u.qty) + " x " + itemName(u.itemId), Fmt.exact(u.price), Theme.MUTED));
			}
			if (f.extraGp > 0)
			{
				fc.add(row("Extra gp", Fmt.exact(f.extraGp), Theme.MUTED));
			}
			JButton del = Theme.button("Delete", Theme.PANEL);
			del.setToolTipText("Delete this recipe flip; its inputs become free for another recipe flip");
			del.addActionListener(e -> recipeBook.deleteRecipeFlip(f.id));
			JPanel delRow = new JPanel(new BorderLayout());
			delRow.setOpaque(false);
			delRow.add(del, BorderLayout.EAST);
			fc.add(delRow);
			tidy(fc);
			JPanel spaced = new JPanel(new BorderLayout());
			spaced.setOpaque(false);
			spaced.setBorder(BorderFactory.createEmptyBorder(3, 0, 0, 0));
			spaced.add(fc);
			sum.add(spaced);
		}
		if (pages > 1)
		{
			JPanel nav = new JPanel(new BorderLayout());
			nav.setOpaque(false);
			JButton prev = Theme.button("<", Theme.PANEL_2);
			JButton next = Theme.button(">", Theme.PANEL_2);
			prev.setEnabled(page > 0);
			next.setEnabled(page < pages - 1);
			prev.addActionListener(e ->
			{
				recipePage.put(r.key, page - 1);
				renderRecipes();
			});
			next.addActionListener(e ->
			{
				recipePage.put(r.key, page + 1);
				renderRecipes();
			});
			JLabel at = Cards.text("Page " + (page + 1) + " of " + pages, Theme.MUTED);
			at.setHorizontalAlignment(javax.swing.SwingConstants.CENTER);
			nav.add(prev, BorderLayout.WEST);
			nav.add(at, BorderLayout.CENTER);
			nav.add(next, BorderLayout.EAST);
			sum.add(nav);
		}
		tidy(sum);
		box.add(sum);
	}

	private static final int RECIPE_PAGE = 5;
	private final Map<String, Integer> recipePage = new java.util.HashMap<>();

	private String itemName(int id)
	{
		String n = flipLog.name(id);
		return n == null || n.isEmpty() ? "Item " + id : n;
	}

	/** One line with a label on the left and its value on the right, both in the given colour (label muted when a value is set). */
	private static JPanel row(String label, String value, java.awt.Color color)
	{
		JPanel p = new JPanel(new BorderLayout(6, 0));
		p.setOpaque(false);
		JLabel l = Cards.text(label, value.isEmpty() ? color : Theme.MUTED);
		JLabel v = Cards.text(value, color);
		p.add(l, BorderLayout.CENTER);
		p.add(v, BorderLayout.EAST);
		p.setMaximumSize(new java.awt.Dimension(Integer.MAX_VALUE, p.getPreferredSize().height));
		return p;
	}

	private static JLabel section(String text)
	{
		JLabel l = Cards.text(text, Theme.GOLD);
		l.setBorder(BorderFactory.createEmptyBorder(3, 0, 1, 0));
		return l;
	}

	private JPanel slotCard(int slot, OfferSnapshot o)
	{
		MarketRow m = board.price(o.getItemId());
		String name = m == null ? "Item " + o.getItemId() : m.getName();
		boolean buying = o.getState() == GrandExchangeOfferState.BUYING || o.getState() == GrandExchangeOfferState.BOUGHT
			|| o.getState() == GrandExchangeOfferState.CANCELLED_BUY;
		String done = o.getState() == GrandExchangeOfferState.BOUGHT || o.getState() == GrandExchangeOfferState.SOLD
			? "done" : o.getQuantitySold() + "/" + o.getTotalQuantity();
		JLabel badge = Cards.text((buying ? "Buy " : "Sell ") + done, buying ? Theme.ACCENT : Theme.GOLD);
		JLabel left = Cards.text("you " + Fmt.gp(o.getPrice()), Theme.MUTED);
		JLabel right = m == null ? Cards.text("...", Theme.MUTED)
			: Cards.text(Fmt.signedGp(m.getMarginNet()), Cards.profitColor(m.getMarginNet()));
		String tip = "<html>Slot " + (slot + 1) + ": " + ConnectPanel.escape(name)
			+ (m == null ? "<br>Loading prices" : "<br>Market buy " + Fmt.gp(m.getBuy()) + " / sell " + Fmt.gp(m.getSell())
			+ "<br>Margin after 2% tax " + Fmt.signedGp(m.getMarginNet()) + " (" + Fmt.pct(m.getRoiNet()) + ")"
			+ "<br>Trend: " + m.getTrend())
			+ "<br>Click for stats · right-click to copy the name</html>";
		JPanel card = Cards.itemCard(items, o.getItemId(), name, badge, left, right, tip);
		JPopupMenu menu = new JPopupMenu();
		JMenuItem copy = new JMenuItem("Copy name (paste in the GE search)");
		copy.addActionListener(e -> Toolkit.getDefaultToolkit().getSystemClipboard()
			.setContents(new StringSelection(name), null));
		menu.add(copy);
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



	/** True when the account's server list already has this flip (same item and quantity, closed within 15 minutes). */
	private boolean onServer(FlipLog.Flip f)
	{
		for (FlipRow r : lastRows)
		{
			if (!r.isOpen() && r.getItemId() == f.itemId && r.getQty() == f.qty && Math.abs(r.getTs() - f.ts) <= 900)
			{
				return true;
			}
		}
		return false;
	}

	/** The account id chosen in the picker; null means all accounts. */
	private String selectedAccount()
	{
		int i = accountBox.getSelectedIndex();
		String base = accountBook.currentBase();
		if (i <= 0)
		{
			// OSRS: this character in the main game (everything when nobody is logged in)
			return base.isEmpty() ? null : base;
		}
		if (i == 1)
		{
			// HCW: this character's separate Hardcore account
			return base.isEmpty() ? null : base + com.ryurex.flipper.api.WorldContext.HC_SUFFIX;
		}
		if (i == 2)
		{
			return null;
		}
		return i - 3 < accountKeys.size() ? accountKeys.get(i - 3) : null;
	}

	/** Rebuild the picker: This account, All accounts, then each account seen. Keeps the previous choice. */
	private void reloadAccounts()
	{
		loadingAccounts = true;
		try
		{
			int keep = accountBox.getSelectedIndex();
			if (keep < 0)
			{
				try
				{
					keep = Integer.parseInt(ui.get("tracking").getOrDefault("account", "0"));
				}
				catch (NumberFormatException e)
				{
					keep = 0;
				}
			}
			java.util.Set<String> ids = new java.util.LinkedHashSet<>(accountBook.all().keySet());
			ids.addAll(sessions.accountIds());
			accountKeys.clear();
			// the current character is already the first two entries; the simulator and the legacy blank account are noise
			String cur = accountBook.currentBase();
			for (String id : ids)
			{
				boolean mine = !cur.isEmpty() && (id.equals(cur) || id.equals(cur + com.ryurex.flipper.api.WorldContext.HC_SUFFIX));
				if (!mine && !id.isEmpty() && !"dev-sim".equals(id))
				{
					accountKeys.add(id);
				}
			}
			accountBox.removeAllItems();
			String base = accountBook.currentBase();
			// OSRS and HCW are separate economies: each gets its own "This account" entry so the split is clear
			accountBox.addItem(base.isEmpty() ? "OSRS: this account (nobody logged in: all)" : "OSRS: This account: " + accountBook.label(base));
			accountBox.addItem(base.isEmpty() ? "HCW: this account (nobody logged in: all)"
				: "HCW: This account: " + accountBook.label(base + com.ryurex.flipper.api.WorldContext.HC_SUFFIX));
			accountBox.addItem("All accounts");
			for (String id : accountKeys)
			{
				accountBox.addItem(accountBook.label(id));
			}
			accountBox.setSelectedIndex(Math.max(0, Math.min(keep, accountBox.getItemCount() - 1)));
		}
		finally
		{
			loadingAccounts = false;
		}
	}
}
