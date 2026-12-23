package com.ryurex.flipper;

import com.google.inject.Provides;
import com.ryurex.flipper.tracking.GeTaxRules;
import com.ryurex.flipper.auth.AuthService;
import com.ryurex.flipper.tracking.BlockList;
import com.ryurex.flipper.tracking.FilepathStore;
import com.ryurex.flipper.tracking.OfferSnapshot;
import com.ryurex.flipper.tracking.OfferSync;
import com.ryurex.flipper.tracking.AccountBook;
import com.ryurex.flipper.tracking.AlertBook;
import com.ryurex.flipper.tracking.BuyLimits;
import net.runelite.api.events.GameTick;
import com.ryurex.flipper.tracking.AlertWatcher;
import com.ryurex.flipper.tracking.FlipLog;
import com.ryurex.flipper.tracking.RecipeBook;
import com.ryurex.flipper.tracking.SkillBoard;
import net.runelite.api.Skill;
import net.runelite.api.events.StatChanged;
import com.ryurex.flipper.tracking.SessionLog;
import com.ryurex.flipper.tracking.SlotBoard;
import com.ryurex.flipper.tracking.Watchlist;
import com.ryurex.flipper.ui.GeHintOverlay;
import com.ryurex.flipper.ui.SlotOverlay;
import com.ryurex.flipper.ui.UiState;
import net.runelite.client.ui.overlay.OverlayManager;
import com.ryurex.flipper.api.AuthMe;
import com.ryurex.flipper.api.RyurexApiClient;
import com.ryurex.flipper.ui.IconCache;
import com.ryurex.flipper.ui.MainPanel;
import com.ryurex.flipper.ui.Theme;
import java.io.IOException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import javax.inject.Inject;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.GrandExchangeOffer;
import net.runelite.api.GrandExchangeOfferState;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.GrandExchangeOfferChanged;
import net.runelite.api.events.WidgetClosed;
import net.runelite.api.events.WidgetLoaded;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.game.ItemManager;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.ui.ClientToolbar;
import net.runelite.client.ui.NavigationButton;

@Slf4j
@PluginDescriptor(
	name = "Ryurexflipper",
	internalName = "ryurex-flipper",
	description = "Grand Exchange flip suggestions, prices and flip tracking from Ryurexflipper",
	tags = {"grand exchange", "flipping", "ge", "ryurex"}
)
public class RyurexFlipperPlugin extends Plugin
{
	@Inject
	private ItemManager itemManager;

	@Inject
	private ClientToolbar clientToolbar;

	@Inject
	private AuthService authService;

	@Inject
	private Client client;

	@Inject
	private RyurexFlipperConfig config;

	@Inject
	private ConfigManager configManager;

	@Inject
	private OfferSync offerSync;

	@Inject
	private IconCache iconCache;

	@Inject
	private BlockList blockList;

	@Inject
	private com.ryurex.flipper.tracking.Favorites favorites;

	@Inject
	private SlotBoard slotBoard;

	@Inject
	private SessionLog sessionLog;

	@Inject
	private Watchlist watchlist;

	@Inject
	private AlertBook alertBook;

	@Inject
	private BuyLimits buyLimits;

	@Inject
	private AccountBook accountBook;

	private boolean awaitName;

	@Inject
	private com.ryurex.flipper.tracking.GeHistoryImport historyImport;

	private int historyDueTick = -1;

	/** Reads RuneLite's own GE history for the current character and adds what was missed. Any thread. */
	public String importGeHistory()
	{
		String profile = configManager.getRSProfileKey();
		if (profile == null)
		{
			return "Log in to a character first";
		}
		String json = configManager.getRSProfileConfiguration("grandexchange", "tradeHistory");
		if (json == null)
		{
			return "No Grand Exchange history found (is RuneLite's Grand Exchange plugin on?)";
		}
		String account = com.ryurex.flipper.api.WorldContext.scopedAccount(OfferSync.accountId(profile));
		com.ryurex.flipper.tracking.GeHistoryImport.Result result = historyImport.importHistory(json, account);
		offerSync.sendHistory(result.fills);
		offerSync.sendHistory(unsentTrades(account));
		return result + (config.syncEnabled() && config.sendOffers() && !result.fills.isEmpty() ? ", sent to your account" : "");
	}

	/**
	 * Every local trade of the last 30 days as a fill. After an outage some were never uploaded; the server
	 * drops the ones it already has (same account, item, side, quantity and price within two minutes).
	 */
	private java.util.List<com.ryurex.flipper.tracking.Fill> unsentTrades(String account)
	{
		java.util.List<com.ryurex.flipper.tracking.Fill> out = new java.util.ArrayList<>();
		long since = System.currentTimeMillis() / 1000 - 30L * 86_400;
		for (com.ryurex.flipper.tracking.TradeLog.Trade t : tradeLog.all(account, 5000))
		{
			if (t.ts < since || t.qty <= 0 || t.price <= 0 || t.itemId <= 0)
			{
				continue;
			}
			String id = "tl-" + t.itemId + "-" + (t.buy ? "b" : "s") + "-" + t.ts + "-" + t.qty + "-" + t.price;
			out.add(new com.ryurex.flipper.tracking.Fill(id, account, 0, t.itemId, t.buy ? "buy" : "sell", t.qty, t.price, t.ts, false));
		}
		return out;
	}

	/** Item names seen on the client thread, safe to read from any thread. */
	private final java.util.Map<Integer, String> itemNames = new java.util.concurrent.ConcurrentHashMap<>();

	/** Client thread only: remember an item's name so worker threads never have to ask the game. */
	private void rememberName(int itemId)
	{
		if (itemId > 0 && !itemNames.containsKey(itemId))
		{
			net.runelite.api.ItemComposition def = client.getItemDefinition(itemId);
			if (def != null && def.getName() != null)
			{
				itemNames.put(itemId, def.getName());
				flipLog.learn(itemId, def.getName());
			}
		}
	}

	@Inject
	private RecipeBook recipeBook;

	@Inject
	private FlipLog flipLog;

	@Inject
	private com.ryurex.flipper.tracking.TradeLog tradeLog;

	@Inject
	private UiState uiState;

	@Inject
	private SkillBoard skillBoard;

	@Inject
	private AlertWatcher alertWatcher;

	private ScheduledFuture<?> alertTimer;
	private boolean fillsHooked;

	@Inject
	private SlotOverlay slotOverlay;

	@Inject
	private GeHintOverlay geHintOverlay;

	@Inject
	private com.ryurex.flipper.ui.SlotHoverOverlay slotHoverOverlay;

	@Inject
	private com.ryurex.flipper.ui.OfferChartOverlay offerChartOverlay;

	@Inject
	private com.ryurex.flipper.tracking.GeHint geHint;

	@Inject
	private com.ryurex.flipper.tracking.SlotSync slotSync;

	@Inject
	private com.ryurex.flipper.tracking.ListSync listSync;

	@Inject
	private com.ryurex.flipper.tracking.OpenItemSync openItemSync;

	@Inject
	private OverlayManager overlayManager;

	@Inject
	private RyurexApiClient api;

	@Inject
	private ScheduledExecutorService executor;

	/** Light "still here" call so the Ryurex desktop app can show the plugin as connected while the panel is closed. */
	private ScheduledFuture<?> heartbeat;

	/** Game tick of the most recent login; the first ticks after it replay every slot. */
	private int loginTick = -1000;
	/** Slots were read once since login (see seedSlots). */
	private boolean slotsSeeded;

	private MainPanel panel;
	private NavigationButton navButton;

	@Inject
	private net.runelite.client.callback.ClientThread clientThread;

	/** Mode changes (main game / Hardcore) refresh what the account screens show. */
	private final Runnable worldRefresh = () ->
	{
		geHint.clearCache();   // the Grand Exchange overlay must not keep the other economy's prices
		accountBook.refresh();
	};

	@Override
	protected void startUp()
	{
		// Exempt items (bonds, ammo, cheap food, tools...) pay no GE tax. The tax code needs names from IDs.
		// Names are read on the client thread (the only thread allowed to) and cached; the sync worker thread only reads the cache.
		GeTaxRules.bindItemNames(itemNames::get);
		try
		{
			iconCache.start(getPluginDirectory().join("icons"));
		}
		catch (IOException e)
		{
			log.warn("Ryurex icons will not be saved to disk: {}", e.getClass().getSimpleName());
		}
		// Built through the injector so the panel gets AuthService and config.
		// no keys have been renamed yet, so there is nothing to migrate; just record the layout version
		if (config.schemaVersion() < RyurexFlipperConfig.SCHEMA_VERSION)
		{
			configManager.setConfiguration(RyurexFlipperConfig.GROUP, "schemaVersion", RyurexFlipperConfig.SCHEMA_VERSION);
		}
		panel = injector.getInstance(MainPanel.class);
		panel.start();

		navButton = NavigationButton.builder()
			.tooltip("Ryurexflipper")
			.icon(Theme.navIcon())
			.priority(5)
			.panel(panel)
			.build();
		com.ryurex.flipper.ui.MainPanel.setHistoryImporter(this::importGeHistory);
		clientToolbar.addNavigation(navButton);
		overlayManager.add(slotOverlay);
		overlayManager.add(geHintOverlay);
		overlayManager.add(slotHoverOverlay);
		overlayManager.add(offerChartOverlay);
		com.ryurex.flipper.api.WorldContext.addListener(worldRefresh);

		try
		{
			FilepathStore store = new FilepathStore(getPluginDirectory());
			offerSync.start(store);
			blockList.start(store);
			favorites.start(store);
			favorites.setResolver(this::itemIdByName);
			sessionLog.start(store);
			watchlist.start(store);
			alertBook.start(store);
			recipeBook.start(store);
			flipLog.start(store);
			recipeBook.setFlipLog(flipLog);
			recipeBook.setTradeLog(tradeLog);
			tradeLog.start(store);
			uiState.start(store);
			accountBook.start(store);
			buyLimits.start(store);
		}
		catch (IOException e)
		{
			log.warn("Ryurex could not open its data folder; nothing will be saved: {}", e.getClass().getSimpleName());
			offerSync.start(null);
			blockList.start(null);
			favorites.start(null);
			sessionLog.start(null);
			watchlist.start(null);
			alertBook.start(null);
			recipeBook.start(null);
			flipLog.start(null);
			tradeLog.start(null);
			uiState.start(null);
			accountBook.start(null);
			buyLimits.start(null);
		}
		if (!fillsHooked)
		{
			offerSync.addFillListener(sessionLog::onFills);
			offerSync.addFillListener(recipeBook::onFills);
			offerSync.addFillListener(tradeLog::onFills);
			offerSync.addFillListener(fills -> recipeBook.autoDetect());
			offerSync.addFillListener(fills ->
			{
				// names let the limits count dose variants together; fills arrive on the sync worker thread
				for (com.ryurex.flipper.tracking.Fill f : fills)
				{
					String known = itemNames.get(f.getItemId());   // worker thread: the cache, never the game
					if (known != null)
					{
						buyLimits.learn(f.getItemId(), known);
					}
				}
				buyLimits.onFills(fills);
			});
			offerSync.addFillListener(fills -> fills.forEach(f -> accountBook.seen(f.getAccount())));
			fillsHooked = true;
		}
		authService.refresh();
		heartbeat = executor.scheduleWithFixedDelay(this::beat, 60, 60, TimeUnit.SECONDS);
		// an item sent from the desktop app opens in the Item tab and brings the panel forward
		openItemSync.start((id, name) ->
		{
			MainPanel p = panel;
			NavigationButton b = navButton;
			if (p == null || b == null)
			{
				return;
			}
			p.openItem(id, name);
			com.ryurex.flipper.ui.Edt.run(() -> clientToolbar.openPanel(b));   // answers arrive on a network thread
		});
		alertTimer = executor.scheduleWithFixedDelay(alertWatcher::check, 45, 60, TimeUnit.SECONDS);
		// Turned on while already logged in (or toggled off and on): RuneLite will not replay the login, so read
		// what the login handler would have read, or the overlays, slot cards and skills stay empty.
		clientThread.invokeLater(this::resumeAfterEnable);
		// the plugin may be switched on while the Grand Exchange is already open
		clientThread.invokeLater(() -> openItemSync.setGeOpen(client.getWidget(net.runelite.api.gameval.InterfaceID.GE_OFFERS, 0) != null));
		log.debug("Ryurexflipper started");
	}

	@Override
	protected void shutDown()
	{
		openItemSync.stop();
		clientToolbar.removeNavigation(navButton);
		overlayManager.remove(slotOverlay);
		overlayManager.remove(geHintOverlay);
		overlayManager.remove(slotHoverOverlay);
		overlayManager.remove(offerChartOverlay);
		slotBoard.clear();
		skillBoard.clear();
		slotsSeeded = false;
		awaitName = false;
		com.ryurex.flipper.api.WorldContext.removeListener(worldRefresh);
		com.ryurex.flipper.api.WorldContext.setHardcore(false);
		if (heartbeat != null)
		{
			heartbeat.cancel(false);
			heartbeat = null;
			slotSync.stop();
			listSync.stop();
		}
		if (alertTimer != null)
		{
			alertTimer.cancel(false);
			alertTimer = null;
		}
		iconCache.stop();
		panel.stop();
		offerSync.stop();
		authService.shutDown();
		panel = null;
		navButton = null;
		log.debug("Ryurexflipper stopped");
	}

	/** Item id for an exact (case-insensitive, trimmed) name, 0 when the item list has no such item. */
	private int itemIdByName(String name)
	{
		String want = name == null ? "" : name.trim();
		for (net.runelite.http.api.item.ItemPrice p : itemManager.search(want))
		{
			if (p.getName() != null && p.getName().trim().equalsIgnoreCase(want))
			{
				return p.getId();
			}
		}
		return 0;
	}

	private void beat()
	{
		slotSync.touch();
		listSync.sync(summary ->
		{
		});
		if (authService.getState().isConnected() && config.syncEnabled())
		{
			api.get("api/v1/plugin/ping", AuthMe.class, r ->
			{
			});
		}
	}

	@Subscribe
	public void onConfigChanged(ConfigChanged event)
	{
		if (!RyurexFlipperConfig.GROUP.equals(event.getGroup()))
		{
			return;
		}
		if ("gameMode".equals(event.getKey()) || "forceHardcore".equals(event.getKey()) || "hardcoreWorlds".equals(event.getKey()))
		{
			// either Hardcore setting changed: re-decide the mode (the world type is read on the client thread)
			clientThread.invokeLater(this::applyWorld);
		}
		if ("showProven".equals(event.getKey()) && panel != null)
		{
			panel.rebuildTabs();
		}
		switch (event.getKey())
		{
			case "apiKey":
			case "baseUrl":
			case "serverMode":
			case "syncEnabled":
				authService.refresh();
				break;
			default:
				break;
		}
	}

	@Subscribe
	public void onGameStateChanged(GameStateChanged event)
	{
		if (event.getGameState() != GameState.LOGGED_IN)
		{
			slotsSeeded = false;
		}
		if (event.getGameState() == GameState.LOGGED_IN)
		{
			// Hardcore Worlds are a separate economy: prices, limits and fills must not mix with the main game.
			// Fires again on every world hop, so hopping between main and Hardcore switches the context.
			applyWorld();
			loginTick = client.getTickCount();
			historyDueTick = loginTick + 8;   // a few ticks later, once the profile and the game's own history are loaded
			awaitName = true;
			for (Skill sk : Skill.values())
			{
				if (sk != Skill.OVERALL)
				{
					skillBoard.update(sk.getName(), client.getRealSkillLevel(sk), client.getBoostedSkillLevel(sk));
				}
			}
		}
		else if (event.getGameState() == GameState.LOGIN_SCREEN)
		{
			slotBoard.clear();
			skillBoard.clear();
			awaitName = false;
			com.ryurex.flipper.api.WorldContext.setHardcore(false);
			accountBook.loggedOut();
		}
	}

	/** Decide main game or Hardcore from the settings and the world the player is on. Client thread only. */
	private void applyWorld()
	{
		boolean hardcore = config.hardcoreWorlds()
			&& client.getGameState() == GameState.LOGGED_IN
			&& isHardcoreByMode();
		if (hardcore != com.ryurex.flipper.api.WorldContext.isHardcore())
		{
			com.ryurex.flipper.api.WorldContext.setHardcore(hardcore);
			slotSync.touch();
		}
	}

	/** The Game mode setting (OSRS / HCW / Auto) decides; the old testing checkbox still forces Hardcore. */
	private boolean isHardcoreByMode()
	{
		RyurexFlipperConfig.GameMode mode = config.gameMode();
		if (mode == RyurexFlipperConfig.GameMode.OSRS)
		{
			return false;
		}
		return mode == RyurexFlipperConfig.GameMode.HCW || config.forceHardcore()
			|| client.getWorldType().contains(net.runelite.api.WorldType.HARDCORE_MAIN);
	}

	/** After the plugin is switched on while logged in: redo the parts of the login handler that need the client. */
	private void resumeAfterEnable()
	{
		if (client.getGameState() != GameState.LOGGED_IN)
		{
			return;
		}
		applyWorld();
		awaitName = true;
		slotsSeeded = false;
		for (Skill sk : Skill.values())
		{
			if (sk != Skill.OVERALL)
			{
				skillBoard.update(sk.getName(), client.getRealSkillLevel(sk), client.getBoostedSkillLevel(sk));
			}
		}
	}

	/**
	 * Clicking a slot that already holds an offer opens that item in the Item tab. Read-only: the click is only
	 * observed, nothing is added to the menu and nothing is sent to the game.
	 */
	@Subscribe
	public void onMenuOptionClicked(net.runelite.api.events.MenuOptionClicked event)
	{
		if (!config.geAutoOpen() || panel == null)
		{
			return;
		}
		int widgetId = event.getParam1();
		for (int i = 0; i < SlotBoard.SLOTS; i++)
		{
			int slotId = net.runelite.api.gameval.InterfaceID.GeOffers.INDEX_0 + i;
			if (widgetId != slotId && !isChildOf(widgetId, slotId))
			{
				continue;
			}
			com.ryurex.flipper.tracking.OfferSnapshot o = slotBoard.get(i);
			if (o != null && o.getState() != net.runelite.api.GrandExchangeOfferState.EMPTY && o.getItemId() > 0)
			{
				net.runelite.api.ItemComposition def = client.getItemDefinition(o.getItemId());
				if (def != null && def.getName() != null)
				{
					panel.openItem(o.getItemId(), def.getName());
				}
			}
			return;
		}
	}

	/** True when the widget with this id sits somewhere under the widget {@code ancestorId}. */
	private boolean isChildOf(int widgetId, int ancestorId)
	{
		net.runelite.api.widgets.Widget w = client.getWidget(widgetId);
		for (int depth = 0; w != null && depth < 6; depth++)
		{
			if (w.getParentId() == ancestorId)
			{
				return true;
			}
			w = w.getParentId() > 0 ? client.getWidget(w.getParentId()) : null;
		}
		return false;
	}

	@Subscribe
	public void onGameTick(GameTick tick)
	{
		if (!slotsSeeded && client.getGameState() == GameState.LOGGED_IN)
		{
			seedSlots();
			slotsSeeded = true;
		}
		if (historyDueTick > 0 && client.getTickCount() >= historyDueTick)
		{
			historyDueTick = -1;
			// names for every item in the history, read here on the client thread
			String hist = configManager.getRSProfileConfiguration("grandexchange", "tradeHistory");
			if (hist != null)
			{
				java.util.regex.Matcher mt = java.util.regex.Pattern.compile("\"i\"\\\\?:(\\d+)").matcher(hist);
				while (mt.find())
				{
					rememberName(Integer.parseInt(mt.group(1)));
				}
			}
			executor.execute(() ->
			{
				try
				{
					log.debug("Ryurex GE history import: {}", importGeHistory());
				}
				catch (RuntimeException e)
				{
					log.warn("Ryurex GE history import failed", e);
				}
			});
		}
		// an item was just opened in a GE offer: show it in the Item tab (side panel only)
		int opened = geHint.newlyOpened();
		if (opened > 0 && config.geAutoOpen() && panel != null)
		{
			net.runelite.api.ItemComposition def = client.getItemDefinition(opened);
			if (def != null && def.getName() != null)
			{
				panel.openItem(opened, def.getName());
			}
		}
		if (!awaitName)
		{
			return;
		}
		String profile = configManager.getRSProfileKey();
		net.runelite.api.Player me = client.getLocalPlayer();
		if (profile != null && me != null && me.getName() != null)
		{
			// the character name stays on this computer; only the anonymous id is ever synced
			accountBook.loggedIn(OfferSync.accountId(profile), me.getName());
			awaitName = false;
		}
	}

	@Subscribe
	public void onStatChanged(StatChanged event)
	{
		skillBoard.update(event.getSkill().getName(), event.getLevel(), event.getBoostedLevel());
	}

	/**
	 * RuneLite only sends offer events when a slot changes (and once per slot at login). If the plugin is turned on
	 * after login, or the dev client reconnects, those events were missed and the slot cards stay empty. Read the
	 * current slots once, for display only: nothing from this is sent to the server.
	 */
	private void seedSlots()
	{
		GrandExchangeOffer[] offers = client.getGrandExchangeOffers();
		if (offers == null)
		{
			return;
		}
		for (int i = 0; i < offers.length && i < SlotBoard.SLOTS; i++)
		{
			GrandExchangeOffer o = offers[i];
			if (o != null && o.getState() != GrandExchangeOfferState.EMPTY && slotBoard.get(i) == null)
			{
				slotBoard.update(i, new OfferSnapshot(o.getState(), o.getItemId(), o.getQuantitySold(),
					o.getTotalQuantity(), o.getPrice(), o.getSpent()));
				rememberName(o.getItemId());
				net.runelite.api.ItemComposition sdef = client.getItemDefinition(o.getItemId());
				if (sdef != null)
				{
					slotSync.learn(o.getItemId(), sdef.getName());
				}
			}
		}
		slotSync.touch();
	}

	@Subscribe
	public void onGrandExchangeOfferChanged(GrandExchangeOfferChanged event)
	{
		// Runs on the client thread: copy the values and hand off, no disk or network here.
		GrandExchangeOffer shown = event.getOffer();
		rememberName(shown.getItemId());
		slotBoard.update(event.getSlot(), new OfferSnapshot(shown.getState(), shown.getItemId(),
			shown.getQuantitySold(), shown.getTotalQuantity(), shown.getPrice(), shown.getSpent()));
		if (shown.getItemId() > 0)
		{
			net.runelite.api.ItemComposition sdef = client.getItemDefinition(shown.getItemId());
			if (sdef != null)
			{
				slotSync.learn(shown.getItemId(), sdef.getName());
			}
		}
		slotSync.touch();
		String profile = configManager.getRSProfileKey();
		if (profile == null)
		{
			return;
		}
		GrandExchangeOffer o = event.getOffer();
		OfferSnapshot snap = new OfferSnapshot(o.getState(), o.getItemId(), o.getQuantitySold(),
			o.getTotalQuantity(), o.getPrice(), o.getSpent());
		boolean loggedIn = client.getGameState() == GameState.LOGGED_IN;
		boolean burst = client.getTickCount() - loginTick <= 2;
		String account = OfferSync.accountId(profile);
		if (accountBook.current().isEmpty())
		{
			accountBook.loggedIn(account, null);
		}
		// Hardcore trades get their own account id: separate open buys, buy limits and flips, same as on the server
		offerSync.ingest(com.ryurex.flipper.api.WorldContext.scopedAccount(account), event.getSlot(), snap, loggedIn, burst);
	}

	@Subscribe
	public void onWidgetLoaded(WidgetLoaded event)
	{
		if (event.getGroupId() == net.runelite.api.gameval.InterfaceID.GE_OFFERS && openItemSync != null)
		{
			openItemSync.setGeOpen(true);
		}
	}

	@Subscribe
	public void onWidgetClosed(WidgetClosed event)
	{
		if (event.getGroupId() == net.runelite.api.gameval.InterfaceID.GE_OFFERS && openItemSync != null)
		{
			openItemSync.setGeOpen(false);
		}
	}

	@Provides
	RyurexFlipperConfig provideConfig(ConfigManager configManager)
	{
		return configManager.getConfig(RyurexFlipperConfig.class);
	}
}
