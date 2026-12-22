# Ryurexflipper (RuneLite plugin)

A RuneLite side panel for Old School RuneScape Grand Exchange flippers. It links RuneLite to
[Ryurexflipper](https://ryurexflipper.bond) and shows flip suggestions, price scans, item stats and your own flip
tracking, next to the game. The plugin is free and so is the access key.

Everything the plugin shows is information. It never types, clicks, or places, changes or cancels an offer for you.

## Contents

1. [What you get](#what-you-get)
2. [Get your free API key](#get-your-free-api-key)
3. [Connect](#connect)
4. [How it works](#how-it-works)
5. [The side panel tabs](#the-side-panel-tabs)
6. [In the Grand Exchange](#in-the-grand-exchange)
7. [Settings](#settings)
8. [What is sent, and what is not](#what-is-sent-and-what-is-not)
9. [Build and run](#build-and-run)
10. [Check before release](#check-before-release)
11. [Troubleshooting](#troubleshooting)

## What you get

- Flip suggestions for the gold you have (Picks), scored from price history and checked against live prices.
- Price scans for dumps, dips and snipes, and Intelligence pages for recipes such as decanting, herb cleaning and item sets.
- An Item tab with buy limit, volume, margin after tax and a 24 hour chart.
- Tracking of your own flips: what you paid, what you got, profit after the 2% Grand Exchange tax.
- A watch list with price alerts.
- Prices drawn on your Grand Exchange slots and a hint card while you set up an offer.

Buy is the lowest price, Sell is the highest, and profit is always shown after the 2% tax. Amounts are shown in
full (for example 1,234,567), never rounded to 1.23M, so you always know the exact number. Chart axes and tight
overlay spots are the only places that use short forms.

## Get your free API key

The server needs a key so it knows a request comes from a real, verified member and so it can rate limit fairly.
The key is free. You get it from the Ryurexflipper Discord bot:

1. Join the Ryurexflipper Discord server and complete verification in the verification channel. The bot gives you the
   Verified role.
2. Go to the **#api** channel. The command only works there. In any other channel the bot deletes your message and
   sends you a warning in a direct message.
3. Type `!apikey` (aliases: `!api_key`, `!request_api_key`). There is a 60 second cooldown per person.
4. The bot sends your key to you in a **direct message**. Enable "Direct messages from server members" first, or the
   bot cannot reach you and will ask you to turn it on and try again.
5. Copy the key. It is shown once. The server keeps only a one-way fingerprint (a SHA-256 hash), so nobody, including
   the owner, can show it to you again.

If you lose the key, run `!apikey new` in #api. That replaces it, and the old key stops working at once.
Never post your key in a channel. Staff can reset or revoke a key (`!apikey_reset`, `!apikey_revoke`).

Under the hood the bot stores only the hash of the key, labelled with your Discord account, in the shared key
registry that the server reads. Every plugin request then carries the key in an `X-API-Key` header, and the server
checks it against the stored hash.

## Connect

1. Install the plugin and open the Ryurex Flipper panel in the RuneLite side bar.
2. Paste the key and press **Connect**. This accepts RuneLite's third-party server warning, because the plugin talks
   to a server that RuneLite does not run.
3. The server URL stays `https://ryurexflipper.bond`. If you change it (only needed for local testing), the plugin
   asks you to connect again. Plain `http://` is accepted only for your own computer.

The panel shows the link state: connecting, connected, or an error with a reason.

## How it works

    RuneLite client                         Ryurexflipper server (ryurexflipper.bond)
    ---------------                         ----------------------------------
    Ryurex Flipper panel and overlays   --HTTPS-->  engine API: prices, scores, stats, picks, scans
    (read only, OkHttp, never                account service: key check, your flips, block list, favourites
    on the client thread)                    prices come from the public OSRS Wiki prices API

1. **Prices.** The server pulls the public OSRS Wiki real-time prices (latest, 5 minute, 1 hour, 24 hour) and keeps
   a one-minute history. The plugin asks for ready-made rows (buy, sell, margin after tax, volume, buy limit,
   trend, quality grade) and draws them.
2. **Scoring.** A statistics engine, not a language model, looks at price history per item: how often the spread
   stays positive after tax, how the price behaves (mean reverting, trending), how many round trips fit in a day.
   Picks then checks each candidate against live prices and the gold you have, and drops what you cannot buy,
   what is too thin, or what has a stale spread.
3. **Your flips.** If you turn it on, the plugin sends each completed Grand Exchange fill (item, price, quantity,
   time). The server matches buys to sells (first in, first out) and works out profit after tax for the Tracking tab.
4. **Sync.** The footer **Sync now** button sends waiting offers (if tracking is on) and merges your block list and
   favourites with the website, so both show the same lists.
5. **Hardcore worlds.** On a Hardcore World the plugin shows and tracks that economy apart from the main game
   (separate prices, limits and flips). Turn the option off to treat every world as main.

Network calls use the injected OkHttp client with `enqueue()`, so nothing blocks the game.

## The side panel tabs

| Tab | What it shows |
|---|---|
| Flips | Your recent flips and open buys, with exact buy and sell prices and profit after tax. |
| Picks | Suggested flips for your gold. Each row says why: margin, how much you can buy, how often the spread held, price pattern, trend. |
| Intel | Intelligence pages: recipes and conversions (decant, herb, item sets and more) with the steps, the skill needed, and exact buy and sell prices. Click a row to open the recipe, and track a recipe in Tracking. |
| Scan | Dumps, dips and snipes: items trading far from their recent average. |
| Item | One item: buy limit and how much you used, volume, margin, grade, 24 hour chart, buy and sell volume. Opens from any list or from the Grand Exchange. |
| Tracking | Profit, tax paid and flips for a time range, your 8 slots with current prices, and tracked recipes. |
| Watch | Items you follow and price alerts (above, below). Alerts notify you when they fire. |
| Settings | Connection, options, theme, block list. |

There is also an "Open on local dashboard" button on the Item tab for people running the stack on their own
computer. It is a developer shortcut and stays.

## In the Grand Exchange

All of these only draw on screen. They are individual options (see Settings) and never change an offer.

- **Hint card** over the search and price prompts: buy and sell price, profit, buy limit left.
- **Slot overlay:** current buy, sell and after-tax margin on each offer slot, plus whether your price is
  competitive, outbid or stale.
- **Slot hover card:** price, state, market prices and a 24 hour chart when you hover a slot.
- **Offer chart:** a 24 hour chart under the offer window, with your price as a dashed line. Hidden while you type.
- **Open item in panel:** when you pick an item in an offer, the panel jumps to its Item tab.

## Settings

| Option | Default | What it does |
|---|---|---|
| Enable Ryurex sync | off (Connect turns it on) | Lets the plugin contact the server for prices. |
| API key | empty | Your key from `!apikey`. |
| Server URL | https://ryurexflipper.bond | Leave as is unless you test locally. |
| Send my GE offers | off | Sends the items, prices and times of your fills so flips show in Tracking. No account name is sent. |
| Rows per page | 12 | Length of the Flips list. |
| Refresh every (seconds) | 60 | How often the open panel reloads. |
| Show prices on GE slots | on | The slot overlay. |
| Open item in panel from GE | on | Jumps the panel to the item you pick. |
| Detail card when hovering a GE slot | on | The hover card. |
| Price chart under the offer window | on | The offer chart. |
| Hardcore Worlds support | on | Separate economy on Hardcore Worlds. |
| Game mode, force Hardcore | auto, off | Pick the economy by hand if auto detection is wrong. |
| Capital | empty | The gold Picks should plan for. |
| Hint card in the Grand Exchange | on | The card over the search and price prompts. |

The exact defaults are in `RyurexFlipperConfig.java`.

## What is sent, and what is not

- **Sent:** your API key (a header), the item ids you look at, your chosen capital for Picks, and, only if you turn
  on *Send my GE offers*, your own fills: item, price, quantity, time.
- **Never sent:** your character name, login, password, chat, location, or any other player's data.
- The server stores a hash of your key, not the key.
- Item icons load from a public CDN (jsDelivr).
- Full privacy text: the privacy page on the website.

## Build and run

Needs JDK 11. From this folder in PowerShell:

    .\build-plugin.ps1              # build and test, jar in build\libs\ryurex-flipper.jar
    .\build-plugin.ps1 -Install     # also copy it to %USERPROFILE%\.runelite\sideloaded-plugins
    .\build-plugin.ps1 -Run         # also start the development client

Or start everything at once from the repository folder (engine, account service, website, desktop app, this client):

    .\v3.ps1 all -RuneLite                  # whole stack plus the dev client
    .\v3.ps1 all -RuneLite -BuildPlugin     # same, building and testing the plugin first
    .\v3.ps1 runelite                       # only the dev client
    .\v3.ps1 stop                           # stops all of it, including this dev client (never your normal RuneLite)

Sideloaded jars load only when RuneLite starts with `--developer-mode`. `gradlew run` starts the development client,
which uses its own settings profile (`ryurex-dev`), so options from your normal client do not carry over. To log in
to the development client, follow RuneLite's "Using Jagex Accounts" wiki page.

The RuneLite client version is pinned in `build.gradle`. Bump it on purpose and run the tests.

## Check before release

    bash tools/compliance_check.sh   # greps for anything the Plugin Hub rules forbid

The plugin follows RuneLite's rules: no reflection, no external processes, no input injection, no autotyping, no
new menu entries, no crowdsourced data about other players, OkHttp and the injected Gson only, file access through
RuneLite's Filepath, and features that use a third-party server are opt-in with the warning text.

## Troubleshooting

- **"Connecting" never finishes:** check the key (no spaces), and that the server URL is the default.
- **Key rejected after `!apikey new`:** the old key stopped working. Paste the new one.
- **Bot did not send a key:** turn on direct messages from server members, make sure you have the Verified role,
  and use the command in #api.
- **Numbers cut off in a card:** tell us which tab. Prices use their own line so they are not clipped.
- **No flips in Tracking:** *Send my GE offers* is off by default. Turn it on, then complete a buy and a sell.
- **Prices look old:** the Item and Scan tabs mark quotes older than ten minutes as stale.

## License

BSD-2-Clause, see `LICENSE`. Not affiliated with Jagex or RuneLite.
