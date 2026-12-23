package com.ryurex.flipper;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.ConfigSection;
import net.runelite.client.config.Range;

@ConfigGroup(RyurexFlipperConfig.GROUP)
public interface RyurexFlipperConfig extends Config
{
	/** Which Grand Exchange economy the plugin shows and tracks. */
	enum GameMode
	{
		AUTO("Auto (detect the world)"),
		OSRS("OSRS (main game)"),
		HCW("HCW (Hardcore Worlds)");

		private final String label;

		GameMode(String label)
		{
			this.label = label;
		}

		public String label()
		{
			return label;
		}

		@Override
		public String toString()
		{
			return label;
		}
	}

	/** Which backend the plugin talks to. Lists, offers and prices all follow this. */
	enum ServerMode
	{
		VPS("VPS (ryurexflipper.bond)"),
		LOCAL("Local (127.0.0.1:3420)"),
		CUSTOM("Custom URL");

		private final String label;

		ServerMode(String label)
		{
			this.label = label;
		}

		@Override
		public String toString()
		{
			return label;
		}
	}

	String VPS_URL = "https://ryurexflipper.bond";
	String LOCAL_URL = "http://127.0.0.1:3420";

	String GROUP = "ryurexflipper";

	@ConfigSection(name = "Connection", description = "Server, API key and what is sent.", position = 0)
	String CONNECTION = "connection";

	@ConfigSection(name = "Game", description = "Game mode and account type.", position = 1)
	String GAME = "game";

	@ConfigSection(name = "Panel", description = "How the side panel lists and refreshes.", position = 2)
	String PANEL = "panel";

	@ConfigSection(name = "Grand Exchange", description = "What the plugin shows or does while the Grand Exchange is open.", position = 3)
	String GRAND_EXCHANGE = "grandExchange";

	@ConfigSection(name = "Sync", description = "How fast the block list and favorites are sent to your account.", position = 4)
	String SYNC = "sync";

	@ConfigItem(
		keyName = "syncChunkSize",
		name = "Items per sync step",
		description = "Block list and favorites are sent in steps of this many items, so a long list does not hit the server's rate limit.",
		position = 0,
		section = SYNC
	)
	@Range(min = 10, max = 500)
	default int syncChunkSize()
	{
		return 100;
	}

	@ConfigItem(
		keyName = "syncChunkIntervalSec",
		name = "Seconds between steps",
		description = "Wait this long between sync steps until the whole list has been sent.",
		position = 1,
		section = SYNC
	)
	@Range(min = 5, max = 600)
	default int syncChunkIntervalSec()
	{
		return 60;
	}

	@ConfigItem(
		keyName = "syncEnabled",
		name = "Enable Ryurex sync",
		description = "Contacts the Ryurex server for prices and (if enabled below) sends your Grand Exchange offers.",
		warning = "This feature submits your IP address to a 3rd-party server not controlled or verified by RuneLite developers",
		position = 0,
		section = CONNECTION
	)
	default boolean syncEnabled()
	{
		return false;
	}

	@ConfigItem(
		keyName = "apiKey",
		name = "API key",
		description = "Your Ryurex API key (from the Discord !apikey command).",
		secret = true,
		position = 1,
		section = CONNECTION
	)
	default String apiKey()
	{
		return "";
	}

	@ConfigItem(
		keyName = "serverMode",
		name = "Server",
		description = "VPS (default), the local engine on this PC, or a custom URL. Favorites, block list, alerts and offers sync to this server only.",
		position = 2,
		section = CONNECTION
	)
	default ServerMode serverMode()
	{
		return ServerMode.VPS;
	}

	@ConfigItem(
		keyName = "baseUrl",
		name = "Custom server URL",
		description = "Used only when Server is set to Custom URL.",
		position = 3,
		section = CONNECTION
	)
	default String baseUrl()
	{
		return "";
	}

	@ConfigItem(
		keyName = "sendOffers",
		name = "Send my GE offers",
		description = "Sends the items, prices and times of your Grand Exchange fills to Ryurex so flips appear on the Tracking page. Trades from the last 30 days that this computer already knows are sent too. No account name is sent.",
		warning = "This feature submits your IP address to a 3rd-party server not controlled or verified by RuneLite developers",
		position = 4,
		section = CONNECTION
	)
	default boolean sendOffers()
	{
		return false;
	}

	@Range(min = 5, max = 40)
	@ConfigItem(
		keyName = "rowsPerPage",
		name = "Rows per page",
		description = "How many items the Flips list shows at once.",
		position = 0,
		section = PANEL
	)
	default int rowsPerPage()
	{
		return 12;
	}

	@Range(min = 30, max = 600)
	@ConfigItem(
		keyName = "refreshSeconds",
		name = "Refresh every (seconds)",
		description = "How often the open panel reloads prices and flips.",
		position = 1,
		section = PANEL
	)
	default int refreshSeconds()
	{
		return 60;
	}

	@ConfigItem(
		keyName = "slotOverlay",
		name = "Show prices on GE slots",
		description = "While the Grand Exchange is open, draws the current buy, sell and after-tax margin on each slot. Uses prices already loaded for the panel.",
		position = 1,
		section = GRAND_EXCHANGE
	)
	default boolean slotOverlay()
	{
		return true;
	}

	@ConfigItem(
		keyName = "geAutoOpen",
		name = "Auto-open item on GE",
		description = "When you open an item in a Grand Exchange offer, the Ryurex panel jumps to that item's Item tab (also when you click a filled slot). Turn off to keep the panel where it is. Only changes the side panel.",
		position = 0,
		section = GRAND_EXCHANGE
	)
	default boolean geAutoOpen()
	{
		return true;
	}

	@ConfigItem(
		keyName = "slotHover",
		name = "Detail card when hovering a GE slot",
		description = "Hover an offer slot in the Grand Exchange to see its price, state, current market prices and a 24h price chart. Only draws on screen.",
		position = 2,
		section = GRAND_EXCHANGE
	)
	default boolean slotHover()
	{
		return true;
	}

	@ConfigItem(
		keyName = "offerChart",
		name = "Price chart under the offer window",
		description = "While you set up an offer, shows a 24h price chart with your offer as a dashed line. Hidden while you type. Only draws on screen.",
		position = 3,
		section = GRAND_EXCHANGE
	)
	default boolean offerChart()
	{
		return true;
	}

	@ConfigItem(
		keyName = "hardcoreWorlds",
		name = "Hardcore Worlds support",
		description = "On a Hardcore World, show and track its separate economy (prices, limits, flips) apart from the main game. Turn off to treat every world as the main game.",
		position = 1,
		section = GAME
	)
	default boolean hardcoreWorlds()
	{
		return true;
	}

	@ConfigItem(
		keyName = "gameMode",
		name = "Game mode",
		description = "Which economy to show and track. Auto follows the world you are on; OSRS or HCW forces one whatever the world.",
		position = 0,
		section = GAME
	)
	default GameMode gameMode()
	{
		return GameMode.AUTO;
	}

	@ConfigItem(
		keyName = "forceHardcore",
		name = "Force Hardcore (testing)",
		description = "For testing only: act as if you were on a Hardcore World, whatever world you are on. Prices, trades and slots then go to the separate Hardcore economy. Leave off for normal play.",
		position = 3,
		section = GAME
	)
	default boolean forceHardcore()
	{
		return false;
	}

	@ConfigItem(
		keyName = "f2pOnly",
		name = "Free-to-play only",
		description = "For free-to-play accounts: only free-to-play items in Flips, Picks and Scan, and only 3 Grand Exchange slots.",
		position = 2,
		section = GAME
	)
	default boolean f2pOnly()
	{
		return false;
	}

	@ConfigItem(
		keyName = "capital",
		name = "Capital (gp)",
		description = "Gold you have to spend, e.g. 5m. The Flips list can fit its picks to this.",
		position = 2,
		section = PANEL
	)
	default String capital()
	{
		return "";
	}

	@ConfigItem(
		keyName = "geHint",
		name = "Show price hint on GE prompts",
		description = "While the Grand Exchange asks for an item or a price, shows the Ryurex item or price for the item open in the panel. You type it yourself; nothing is filled in for you.",
		position = 4,
		section = GRAND_EXCHANGE
	)
	default boolean geHint()
	{
		return true;
	}

	@ConfigItem(
		keyName = "showProven",
		name = "Show Proven flips tab",
		description = "Shows the Proven tab: flips Ryurex's own paper engine has proven over several days. Applies at once.",
		position = 4,
		section = PANEL
	)
	default boolean showProven()
	{
		return true;
	}

	@ConfigItem(
		keyName = "potionShare",
		name = "Potion volume share (%)",
		description = "Intelligence > Potions plans to take this percent of the market's traded volume when it estimates 4 hour and full day profit. Allowed: 5, 10, 20, 30, 50 (other numbers snap to the nearest).",
		position = 3,
		section = PANEL
	)
	@Range(min = 5, max = 50)
	default int potionShare()
	{
		return 10;
	}

	/** Config layout version. Bump it, and migrate old keys at startup, whenever a key is ever renamed. */
	int SCHEMA_VERSION = 1;

	@ConfigItem(
		keyName = "schemaVersion",
		name = "",
		description = "",
		hidden = true
	)
	default int schemaVersion()
	{
		return 0;
	}
}
