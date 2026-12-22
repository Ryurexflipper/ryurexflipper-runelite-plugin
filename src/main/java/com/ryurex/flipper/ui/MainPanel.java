package com.ryurex.flipper.ui;

import com.ryurex.flipper.RyurexFlipperConfig;
import com.ryurex.flipper.api.RyurexApiClient;
import com.ryurex.flipper.api.WorldContext;
import com.ryurex.flipper.auth.AuthService;
import com.ryurex.flipper.auth.AuthState;
import com.ryurex.flipper.tracking.BlockList;
import com.ryurex.flipper.tracking.OfferSync;
import com.ryurex.flipper.tracking.AccountBook;
import com.ryurex.flipper.tracking.AlertBook;
import com.ryurex.flipper.tracking.BuyLimits;
import com.ryurex.flipper.tracking.GeHint;
import com.ryurex.flipper.tracking.FlipLog;
import com.ryurex.flipper.tracking.RecipeBook;
import com.ryurex.flipper.tracking.SkillBoard;
import com.ryurex.flipper.tracking.SessionLog;
import com.ryurex.flipper.tracking.SlotBoard;
import com.ryurex.flipper.tracking.Watchlist;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.util.Arrays;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import javax.inject.Inject;
import javax.inject.Named;
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.ui.PluginPanel;

/**
 * Sidebar root: a "connect" card until the key is accepted, then the account card with tabs.
 * Data refreshes every 60 s, but only while this panel is open and the link is connected.
 */
public class MainPanel extends PluginPanel
{
	/** The tabs for the current settings: the Proven tab sits right after Picks when its setting is on. */
	private java.util.List<Tab> currentTabs()
	{
		java.util.List<Tab> out = new java.util.ArrayList<>(allTabs);
		if (config.showProven())
		{
			if (provenTab == null)
			{
				provenTab = new ProvenTab(apiClient, iconCache, blockListRef);
			}
			int at = 0;
			for (int i = 0; i < out.size(); i++)
			{
				if ("Picks".equals(out.get(i).title()))
				{
					at = i + 1;
				}
			}
			out.add(at, provenTab);
		}
		return out;
	}

	private static final String CONNECT = "connect";
	private static final String ACCOUNT = "account";
	
	private final AuthService auth;
	private final ScheduledExecutorService executor;
	private final RyurexFlipperConfig config;
	private final CardLayout cards = new CardLayout();
	private final JPanel deck = new JPanel(cards);
	private final ConnectPanel connectPanel;
	private AccountPanel accountPanel;
	private final java.util.List<Tab> allTabs;
	private ProvenTab provenTab;
	private final RyurexApiClient apiClient;
	private final IconCache iconCache;
	private final BlockList blockListRef;
	private final Consumer<AuthState> listener = s -> Edt.run(() -> render(s));
	/** Shown only on a Hardcore World, where prices and trades are a separate economy. */
	private final JLabel hardcoreBadge = new JLabel("HARDCORE WORLD: separate economy", SwingConstants.CENTER);
	private final Runnable worldListener = () -> Edt.run(this::worldChanged);
	private final javax.swing.JComboBox<RyurexFlipperConfig.GameMode> modeBox =
		new javax.swing.JComboBox<>(RyurexFlipperConfig.GameMode.values());
	private boolean syncingMode;

	private boolean accountWasShown;
	private boolean visible;
	private boolean connected;
	private ScheduledFuture<?> poll;
	private PriceRefreshLabel priceRefresh;

	/** Lets the plugin hand the Settings tab its "import GE history" action. */
	public static void setHistoryImporter(java.util.function.Supplier<String> importer)
	{
		SettingsTab.historyImporter = importer;
	}

	@Inject
	public MainPanel(AuthService auth, RyurexFlipperConfig config, RyurexApiClient api, IconCache items,
		ScheduledExecutorService executor, ConfigManager configManager, BlockList blockList, com.ryurex.flipper.tracking.FlipBackfill flipBackfill, com.ryurex.flipper.tracking.ListSync listSync, com.ryurex.flipper.tracking.Favorites favorites, OfferSync offerSync, SlotBoard slotBoard, SessionLog sessionLog, Watchlist watchlist, AlertBook alertBook, RecipeBook recipeBook, SkillBoard skillBoard, FlipLog flipLog, com.ryurex.flipper.tracking.TradeLog tradeLog, AccountBook accountBook, BuyLimits buyLimits, UiState uiState, GeHint geHint,
		@Named("developerMode") boolean developerMode)
	{
		super(false);
		this.auth = auth;
		this.executor = executor;
		this.config = config;
		setLayout(new BorderLayout());
		Theme.surface(this, Theme.BG);
		setBorder(BorderFactory.createEmptyBorder(Theme.GAP, Theme.GAP, Theme.GAP, Theme.GAP));

		SettingsTab.manualTrades = () -> ManualTradeWindow.show(api, tradeLog, flipLog, accountBook);
		connectPanel = new ConnectPanel(auth, config);
		// The sync row (Sync now, and the developer test buttons) lives in the Settings tab now.
		FooterPanel syncPanel = new FooterPanel(offerSync, config, blockList, favorites, flipBackfill, listSync, this::reloadNow);
		this.apiClient = api;
		this.iconCache = items;
		this.blockListRef = blockList;
		allTabs = Arrays.asList(new DashboardTab(api, items, config, blockList, watchlist, uiState, buyLimits, accountBook, favorites), new PicksTab(api, items, config, watchlist, blockList, favorites), new IntelligenceTab(api, items, recipeBook, skillBoard, uiState, config), new ScanTab(api, items, watchlist, uiState, blockList, favorites), new ItemTab(api, items, watchlist, favorites, buyLimits, accountBook, geHint, blockList, flipLog, tradeLog, recipeBook, developerMode), new TrackingTab(api, items, slotBoard, sessionLog, recipeBook, flipLog, tradeLog, accountBook, uiState), new WatchTab(api, items, watchlist, alertBook, favorites),
			new ListsTab(api, items, blockList, favorites),
			new SettingsTab(config, configManager, auth, blockList, offerSync, syncPanel));
		accountPanel = new AccountPanel(auth, currentTabs());
		Theme.surface(deck, Theme.BG);
		deck.add(connectPanel, CONNECT);
		deck.add(accountPanel, ACCOUNT);
		add(deck, BorderLayout.CENTER);
		priceRefresh = new PriceRefreshLabel(api);
		add(priceRefresh, BorderLayout.SOUTH);

		hardcoreBadge.setFont(Theme.body());
		hardcoreBadge.setForeground(java.awt.Color.WHITE);
		hardcoreBadge.setOpaque(true);
		hardcoreBadge.setBackground(new java.awt.Color(0xdc2626));
		hardcoreBadge.setBorder(BorderFactory.createEmptyBorder(3, 4, 3, 4));
		hardcoreBadge.setToolTipText("Prices, limits and flips here are tracked apart from the main game");
		hardcoreBadge.setVisible(WorldContext.isHardcore());
		// Game mode dropdown (OSRS / HCW / Auto), always at the top so the mode is never a guess
		modeBox.setFont(Theme.body());
		modeBox.setToolTipText("Game mode: Auto follows the world you are on; OSRS or HCW forces one economy");
		modeBox.setSelectedItem(config.gameMode());
		modeBox.addActionListener(e ->
		{
			if (!syncingMode && modeBox.getSelectedItem() != config.gameMode())
			{
				configManager.setConfiguration(RyurexFlipperConfig.GROUP, "gameMode", modeBox.getSelectedItem());
			}
		});
		JPanel header = new JPanel(new BorderLayout(0, 2));
		header.setOpaque(false);
		header.add(modeBox, BorderLayout.NORTH);
		header.add(hardcoreBadge, BorderLayout.SOUTH);
		modeBox.setVisible(config.hardcoreWorlds());
		add(header, BorderLayout.NORTH);
	}

	/** The Proven setting changed: rebuild the tab bar at once, keeping the tab on screen when it still exists. */
	public void rebuildTabs()
	{
		Edt.run(() ->
		{
			String keep = accountPanel.activeTitle();
			deck.remove(accountPanel);
			accountPanel = new AccountPanel(auth, currentTabs());
			accountPanel.select(keep);
			deck.add(accountPanel, ACCOUNT);
			if (connected || accountWasShown)
			{
				cards.show(deck, ACCOUNT);
			}
			deck.revalidate();
			deck.repaint();
		});
	}

	/** The player moved between the main game and a Hardcore World: show the badge and reload prices. */
	private void worldChanged()
	{
		syncingMode = true;
		try
		{
			// the dropdown follows changes made in the settings tab or RuneLite's config too
			modeBox.setSelectedItem(config.gameMode());
			modeBox.setVisible(config.hardcoreWorlds());
		}
		finally
		{
			syncingMode = false;
		}
		hardcoreBadge.setVisible(WorldContext.isHardcore());
		revalidate();
		if (connected)
		{
			accountPanel.worldChanged();
		}
	}

	/** Reload the tab on screen (used by the footer's Sync now button). */
	private void reloadNow()
	{
		accountPanel.refreshActive(true);
	}

	public void start()
	{
		auth.addListener(listener);
		WorldContext.addListener(worldListener);
	}

	public void stop()
	{
		auth.removeListener(listener);
		WorldContext.removeListener(worldListener);
		stopPolling();
	}

	@Override
	public void onActivate()
	{
		visible = true;
		updatePolling(true);
	}

	@Override
	public void onDeactivate()
	{
		visible = false;
		updatePolling(false);
	}

	private void updatePolling(boolean refreshNow)
	{
		if (visible && connected)
		{
			if (refreshNow)
			{
				accountPanel.refreshActive(false);
			}
			priceRefresh.start();
			if (poll == null)
			{
				poll = executor.scheduleWithFixedDelay(() -> Edt.run(() -> accountPanel.refreshActive(true)),
					pollSeconds(), pollSeconds(), TimeUnit.SECONDS);
			}
		}
		else
		{
			stopPolling();
		}
	}

	private long pollSeconds()
	{
		return Math.max(30, config.refreshSeconds());
	}

	/** A panel setting changed (rows per page, refresh interval): restart the timer and reload. */
	public void settingsChanged()
	{
		Edt.run(() ->
		{
			stopPolling();
			updatePolling(true);
			accountPanel.refreshActive(true);
		});
	}

	private void stopPolling()
	{
		priceRefresh.stop();
		if (poll != null)
		{
			poll.cancel(false);
			poll = null;
		}
	}

	private void render(AuthState state)
	{
		// Stay on the account card for transient problems (offline, rate limit) once linked.
		boolean showAccount = state.isConnected()
			|| (state.getAccount() == null && accountWasShown && (state.getPhase() == AuthState.Phase.OFFLINE
			|| state.getPhase() == AuthState.Phase.ERROR || state.getPhase() == AuthState.Phase.CONNECTING));
		accountWasShown = showAccount;
		boolean wasConnected = connected;
		connected = state.isConnected();
		if (showAccount)
		{
				cards.show(deck, ACCOUNT);
		}
		else
		{
			connectPanel.showStatus(state);
			cards.show(deck, CONNECT);
		}
		updatePolling(connected && !wasConnected);
	}

	/** Switch to the Item tab and load this item (for example when it is opened in the Grand Exchange). */
	public void openItem(int id, String name)
	{
		Edt.run(() -> accountPanel.openItem(id, name));
	}
}
