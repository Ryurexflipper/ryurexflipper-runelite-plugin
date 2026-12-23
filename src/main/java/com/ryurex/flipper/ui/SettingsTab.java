package com.ryurex.flipper.ui;

import com.ryurex.flipper.RyurexFlipperConfig;
import com.ryurex.flipper.api.RyurexApiClient;
import com.ryurex.flipper.auth.AuthService;
import com.ryurex.flipper.auth.AuthState;
import com.ryurex.flipper.tracking.BlockList;
import java.awt.BorderLayout;
import java.awt.GridLayout;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.util.LinkBrowser;

/**
 * Settings inside the sidebar, kept short: the link status, Sync now, game mode and the account and trade history
 * actions. Every other option (server, sync and offers, free-to-play, Hardcore, list size, capital, Grand Exchange
 * extras) lives in RuneLite's own plugin settings.
 */
class SettingsTab implements Tab
{
	private final RyurexFlipperConfig config;
	private final ConfigManager configManager;
	private final JPanel root = new JPanel(new BorderLayout());
	private final JComboBox<RyurexFlipperConfig.GameMode> gameMode =
		new JComboBox<>(RyurexFlipperConfig.GameMode.values());
	private final JLabel note = Cards.text(" ", Theme.MUTED);
	private boolean loading;

	private final JLabel trackingStatus = new JLabel(" ");
	private final JLabel connName = new JLabel(" ");
	private final JLabel connRole = new JLabel(" ");
	private final JLabel connStatus = new JLabel(" ");

	/** Set by the plugin: runs the GE history import and returns a one-line result. */
	static volatile java.util.function.Supplier<String> historyImporter;
	/** Opens the "Add a trade by hand" window; set by the main panel once the trade log is ready. */
	static volatile Runnable manualTrades;

	SettingsTab(RyurexFlipperConfig config, ConfigManager configManager, AuthService auth, BlockList blocked, com.ryurex.flipper.tracking.OfferSync offerSync, JComponent syncPanel)
	{
		this.config = config;
		this.configManager = configManager;
		Theme.surface(root, Theme.BG);

		JPanel body = new JPanel();
		body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
		Theme.surface(body, Theme.BG);

		// Who is linked, their role and the link status.
		body.add(section("Connection"));
		connName.setFont(Theme.title());
		connName.setForeground(Theme.TEXT);
		connRole.setFont(Theme.body());
		connRole.setForeground(Theme.GOLD);
		connStatus.setFont(Theme.body());
		trackingStatus.setFont(Theme.body());
		JPanel connCard = new Theme.Round(new BorderLayout(), Theme.PANEL, true);
		connCard.setLayout(new BoxLayout(connCard, BoxLayout.Y_AXIS));
		connCard.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
		JPanel connTop = new JPanel(new BorderLayout(4, 0));
		connTop.setOpaque(false);
		connTop.add(connName, BorderLayout.CENTER);
		connTop.add(connRole, BorderLayout.EAST);
		connTop.setAlignmentX(0f);
		connStatus.setAlignmentX(0f);
		trackingStatus.setAlignmentX(0f);
		connCard.add(connTop);
		connCard.add(connStatus);
		connCard.add(trackingStatus);
		body.add(left(connCard));
		auth.addListener(state -> Edt.run(() -> showConnection(state)));
		showConnection(auth.getState());
		offerSync.addListener(st -> Edt.run(() -> showTracking(st)));
		showTracking(offerSync.getStatus());
		body.add(left(syncPanel));

		body.add(section("Game"));
		gameMode.setFont(Theme.body());
		gameMode.setToolTipText("Auto follows the world you are on; OSRS or HCW forces one economy");
		gameMode.addActionListener(e -> save("gameMode", gameMode.getSelectedItem()));
		body.add(row("Game mode", gameMode));

		body.add(section("Trades"));
		JPanel trades = new JPanel(new GridLayout(1, 2, 4, 0));
		Theme.surface(trades, Theme.BG);
		JButton importBtn = Theme.button("Import GE history", Theme.PANEL_2);
		importBtn.setToolTipText("<html>Reads RuneLite's own Grand Exchange history (the History window) and adds trades, flips and<br>"
			+ "recipe totals this plugin missed. Nothing is counted twice. Sent to your account only if \"Send my GE offers\" is on.</html>");
		JLabel importStatus = Cards.text(" ", Theme.MUTED);
		importBtn.addActionListener(e ->
		{
			java.util.function.Supplier<String> run = historyImporter;
			importStatus.setText(run == null ? "Not ready yet" : "Importing...");
			if (run != null)
			{
				new Thread(() ->
				{
					String result = run.get();
					Edt.run(() -> importStatus.setText(Cards.wrap(result)));
				}, "ryurex-ge-history").start();
			}
		});
		JButton manualBtn = Theme.button("Add trade by hand", Theme.PANEL_2);
		manualBtn.setToolTipText("<html>Missed a trade or want a different buy price? Add it by hand.<br>A buy sets what you paid for the stock you hold;<br>"
			+ "a sell becomes a flip priced with that cost.</html>");
		manualBtn.addActionListener(e ->
		{
			Runnable r = manualTrades;
			if (r != null)
			{
				r.run();
			}
		});
		trades.add(importBtn);
		trades.add(manualBtn);
		body.add(left(trades));
		body.add(left(importStatus));

		body.add(section("Account"));
		JPanel account = new JPanel(new GridLayout(1, 3, 4, 0));
		Theme.surface(account, Theme.BG);
		JButton site = Theme.button("Open site", Theme.PANEL_2);
		site.addActionListener(e -> LinkBrowser.browse(Fmt.SITE));
		JButton recheck = Theme.button("Recheck", Theme.PANEL_2);
		recheck.addActionListener(e -> auth.forceRefresh());
		JButton disconnect = Theme.button("Disconnect", Theme.PANEL_2);
		disconnect.addActionListener(e -> auth.disconnect());
		account.add(site);
		account.add(recheck);
		account.add(disconnect);
		body.add(left(account));

		JLabel more = Cards.text("More options: RuneLite settings > Ryurexflipper", Theme.MUTED);
		more.setToolTipText("Server, sync, offers, free-to-play, Hardcore, list size, capital and Grand Exchange extras");
		body.add(left(more));
		body.add(left(Cards.text("Ryurexflipper " + RyurexApiClient.VERSION, Theme.MUTED)));
		body.add(left(note));

		JPanel wrap = new JPanel(new BorderLayout());
		Theme.surface(wrap, Theme.BG);
		wrap.add(body, BorderLayout.NORTH);
		root.add(wrap, BorderLayout.CENTER);
	}

	private static JComponent section(String title)
	{
		JLabel l = new JLabel(title);
		l.setFont(Theme.title());
		l.setForeground(Theme.ACCENT);
		JPanel p = new JPanel(new BorderLayout());
		Theme.surface(p, Theme.BG);
		p.setBorder(BorderFactory.createEmptyBorder(8, 0, 3, 0));
		p.add(l, BorderLayout.CENTER);
		p.setAlignmentX(0f);
		return p;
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

	private static JComponent row(String label, JComponent control)
	{
		JPanel p = new JPanel(new BorderLayout(6, 0));
		Theme.surface(p, Theme.BG);
		p.setBorder(BorderFactory.createEmptyBorder(2, 0, 2, 0));
		p.add(Cards.text(label, Theme.TEXT), BorderLayout.CENTER);
		p.add(control, BorderLayout.EAST);
		p.setAlignmentX(0f);
		return p;
	}

	private void save(String key, Object value)
	{
		if (!loading)
		{
			configManager.setConfiguration(RyurexFlipperConfig.GROUP, key, value);
		}
	}

	static boolean isLoopbackUrl(String url)
	{
		try
		{
			String h = new java.net.URI(url).getHost();
			h = h == null ? "" : h.toLowerCase();
			return h.equals("localhost") || h.equals("::1") || h.equals("[::1]") || h.matches("127(\\.\\d{1,3}){3}");
		}
		catch (java.net.URISyntaxException e)
		{
			return false;
		}
	}

	/** Whether offers are being sent, how many wait, when the last send went through (moved here from the panel footer). */
	private void showTracking(com.ryurex.flipper.tracking.OfferSync.Status st)
	{
		if (!config.syncEnabled() || st == null || !st.isActive())
		{
			trackingStatus.setForeground(Theme.MUTED);
			trackingStatus.setText("GE tracking is off");
			return;
		}
		trackingStatus.setForeground(st.getQueued() > 0 ? Theme.WARN : Theme.OK);
		String last = st.getLastSyncSeconds() > 0 ? Fmt.ago(st.getLastSyncSeconds(), System.currentTimeMillis() / 1000) : "never";
		trackingStatus.setText("GE tracking on · " + st.getQueued() + " waiting · sync " + last);
	}

	private void showConnection(AuthState state)
	{
		if (state.getAccount() != null)
		{
			connName.setText(state.getAccount().displayName());
			String r = state.getAccount().getRole();
			connRole.setText(r == null || r.isEmpty() ? " " : r);
		}
		connStatus.setForeground(Theme.colorFor(state.getPhase()));
		connStatus.setText(state.getMessage() == null || state.getMessage().isEmpty() ? " " : state.getMessage());
	}

	@Override
	public String title()
	{
		return "Settings";
	}

	@Override
	public JComponent view()
	{
		return root;
	}

	/** Re-read the stored values whenever the tab opens, so changes made in RuneLite's own config show up. */
	@Override
	public void refresh(boolean force)
	{
		loading = true;
		try
		{
			gameMode.setSelectedItem(config.gameMode());
		}
		finally
		{
			loading = false;
		}
	}
}
