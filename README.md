<div align="center">

<img src="icon.png" alt="Ryurexflipper" width="72">

# Ryurexflipper for RuneLite

**Grand Exchange flip suggestions, prices and flip tracking, in a RuneLite side panel.**

[Website](https://ryurexflipper.bond) ·
[Plugin docs](https://ryurexflipper.bond/docs/plugin.html) ·
[All docs](https://ryurexflipper.bond/docs/index.html) ·
[Discord](https://discord.gg/kYqgq2uDvB) ·
[Privacy](https://ryurexflipper.bond/privacy) ·
[Report a problem](../../issues)

</div>

The plugin is free, and so is the API key it needs. **It only shows information:** it never clicks, types, or places,
changes or cancels an offer for you.

## What you get

- **Picks:** flip suggestions that fit the gold you have.
- **Scan:** dumps, dips and underpriced items.
- **Item details:** buy limit, volume, margin after tax and a 24-hour chart.
- **Intelligence:** profit on decanting, herb cleaning, item sets and more.
- **Tracking:** your own flips, with profit after the 2% Grand Exchange tax. Off until you turn it on.
- **Watch list:** price alerts for the items you follow.
- **Grand Exchange overlays:** current prices on your offer slots, and a price hint while you set up an offer.

Profit is always shown after tax.

## Screenshots

| Picks | Scan | Item details |
|:---:|:---:|:---:|
| <img src="docs/images/picks.png" alt="Picks tab with flip suggestions for 50 million gp" width="240"> | <img src="docs/images/scan.png" alt="Scan tab listing items that dropped in price" width="240"> | <img src="docs/images/item.png" alt="Item tab with a 24-hour chart and profit after tax" width="240"> |

**On your Grand Exchange slots:** hover an offer to see whether its price is still competitive.

<img src="docs/images/offer-slot.png" alt="Hover card on an offer slot with current prices, profit after tax and a price chart" width="360">

## Get started

1. Join the [Discord server](https://discord.gg/kYqgq2uDvB) and finish verification.
2. Type `!apikey` in the **#api** channel. The bot sends you a free key in a direct message.
3. Open the Ryurexflipper panel in RuneLite, paste the key and press **Connect**.
4. Read the notice about the third-party server and accept it if you agree.

Lost your key? `!apikey new` replaces it, and the old key stops working.

### Use it with your own PC (local API key)

If you run the [Ryurexflipper engine](https://github.com/Ryurexflipper/RYUREX-OSRS-Ultimate-Flipper) yourself, the plugin
can use that instead of ryurexflipper.bond:

1. In the Ryurexflipper desktop app, open **Settings** and find **RuneLite plugin - local API key (this PC only)**.
2. Press **Make local API key** and copy the key.
3. In this plugin's settings, set **Server** to **Local (127.0.0.1:3420)** and paste the key into **API key**.

This key only works with the engine on your own PC. Your `!apikey` key is for ryurexflipper.bond.

More help: [plugin docs](https://ryurexflipper.bond/docs/plugin.html).

## What is sent

Nothing is sent to Ryurexflipper until you press **Connect** and accept the notice.

| Sent | When |
|---|---|
| Your IP address and API key | With every request to ryurexflipper.bond |
| The items you look at, and your capital for Picks | When you use those tabs |
| Your favourites, block list and alerts | To keep them in sync with your account |
| Your own Grand Exchange offers: item, price, quantity, time, and a hash that keeps your accounts apart | **Only if you turn on "Send my GE offers"** |

**Never sent:** your character name, login, password, chat, location, or anything about other players.

Item icons are downloaded from RuneLite's public files on the jsDelivr CDN. Your API key is never sent there.

## Settings worth knowing

| Setting | Default | What it does |
|---|---|---|
| Enable Ryurex sync | Off (Connect turns it on) | Lets the plugin contact the server |
| Send my GE offers | Off | Tracks your flips |
| Show prices on GE slots | On | The overlay on your offer slots |
| Free-to-play only | Off | Hides members items |
| Hardcore Worlds support | On | Keeps that economy separate from the main game |

## Problems?

- **Key rejected:** paste it again without spaces. If you ran `!apikey new`, use the newest key.
- **The bot sent no key:** allow direct messages from server members, and check that you have the Verified role.
- **No flips in Tracking:** turn on "Send my GE offers", then complete a buy and a sell.

## Build it yourself

You need JDK 11.

```bash
./gradlew test    # run the tests
./gradlew run     # start a development client with the plugin
```

`bash tools/compliance_check.sh` searches the code for things the Plugin Hub does not allow.

## License

[BSD-2-Clause](LICENSE). This is an independent fan project, not affiliated with Jagex or RuneLite.
