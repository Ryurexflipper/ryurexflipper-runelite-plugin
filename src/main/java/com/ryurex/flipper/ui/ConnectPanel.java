package com.ryurex.flipper.ui;

import com.ryurex.flipper.RyurexFlipperConfig;
import com.ryurex.flipper.api.ServerTarget;
import com.ryurex.flipper.auth.AuthService;
import com.ryurex.flipper.auth.AuthState;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;

/** Logged-out card: explains how to get a key, takes it, asks consent, connects. */
class ConnectPanel extends JPanel
{
	static final String CONSENT_TEXT = "<html><body style='width:220px'>Ryurexflipper will send requests, including your IP address "
		+ "and your API key, to ryurexflipper.bond, a third-party server not controlled by the RuneLite developers."
		+ " Item icons are loaded from the public jsDelivr CDN."
		+ "<br><br>Continue?</body></html>";

	private final AuthService auth;
	private final JPasswordField keyField = new JPasswordField();
	private final JButton connect = Theme.button("Connect", Theme.ACCENT);
	private final JLabel status = new JLabel(" ");
	private final JLabel server = new JLabel();
	private final JLabel mode = new JLabel();
	private final RyurexFlipperConfig config;

	ConnectPanel(AuthService auth, RyurexFlipperConfig config)
	{
		this.auth = auth;
		this.config = config;
		setLayout(new BorderLayout());
		Theme.surface(this, Theme.BG);

		JPanel card = new JPanel();
		card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
		Theme.surface(card, Theme.PANEL);
		card.setBorder(Theme.card());

		JLabel title = new JLabel("Ryurexflipper");
		title.setFont(Theme.title());
		title.setForeground(Theme.ACCENT);
		card.add(left(title));
		card.add(Box.createVerticalStrut(Theme.GAP));

		JLabel steps = new JLabel("<html><body style='width:170px'>"
			+ "1. In the Ryurex Discord, open #api.<br>"
			+ "2. Type <b>!apikey</b> and copy the key.<br>"
			+ "3. Paste it below and press Connect.</body></html>");
		steps.setFont(Theme.body());
		steps.setForeground(Theme.MUTED);
		card.add(left(steps));
		card.add(Box.createVerticalStrut(Theme.GAP));

		keyField.setBackground(Theme.INPUT);
		keyField.setForeground(Theme.TEXT);
		keyField.setCaretColor(Theme.TEXT);
		keyField.setBorder(BorderFactory.createCompoundBorder(
			new Theme.RoundBorder(Theme.BORDER, Theme.ARC), BorderFactory.createEmptyBorder(4, 8, 4, 8)));
		keyField.setMaximumSize(new Dimension(Integer.MAX_VALUE, 28));
		keyField.setToolTipText("API key (hidden)");
		keyField.addActionListener(e -> onConnect());
		card.add(left(keyField));
		card.add(Box.createVerticalStrut(Theme.GAP));

		connect.addActionListener(e -> onConnect());
		card.add(left(connect));
		card.add(Box.createVerticalStrut(Theme.GAP));

		status.setFont(Theme.body());
		status.setForeground(Theme.MUTED);
		card.add(left(status));

		showServer();
		server.setFont(Theme.body());
		server.setForeground(Theme.MUTED);
		card.add(Box.createVerticalStrut(Theme.GAP));
		card.add(left(server));
		mode.setFont(Theme.body());
		mode.setForeground(Theme.MUTED);
		card.add(Box.createVerticalStrut(Theme.GAP));
		card.add(left(mode));

		add(card, BorderLayout.NORTH);
	}

	private static Component left(javax.swing.JComponent c)
	{
		c.setAlignmentX(Component.LEFT_ALIGNMENT);
		return c;
	}

	private void onConnect()
	{
		char[] chars = keyField.getPassword();
		String key = new String(chars).trim();
		java.util.Arrays.fill(chars, '\0');
		if (key.isEmpty())
		{
			showStatus(AuthState.of(AuthState.Phase.NO_KEY, "Paste your API key first."));
			return;
		}
		int answer = JOptionPane.showConfirmDialog(this, CONSENT_TEXT, "Ryurexflipper",
			JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
		if (answer != JOptionPane.YES_OPTION)
		{
			return;
		}
		keyField.setText("");
		auth.connect(key);
	}

	private void showServer()
	{
		server.setText("<html><body style='width:170px'>Server: " + escape(ServerTarget.url(config)) + "</body></html>");
	}

	/** Called on the EDT. Re-reads the server URL so a settings change shows without a restart. */
	void showStatus(AuthState state)
	{
		showServer();
		mode.setText("<html><body style='width:170px'>"
			+ escape(ServerTarget.modeLabel(ServerTarget.url(config), state.isConnected())) + "</body></html>");
		connect.setEnabled(state.getPhase() != AuthState.Phase.CONNECTING);
		String msg = state.getMessage() == null || state.getMessage().isEmpty() ? " " : state.getMessage();
		status.setText("<html><body style='width:170px'>" + escape(msg) + "</body></html>");
		status.setForeground(Theme.colorFor(state.getPhase()));
	}

	static String escape(String s)
	{
		return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
	}
}
