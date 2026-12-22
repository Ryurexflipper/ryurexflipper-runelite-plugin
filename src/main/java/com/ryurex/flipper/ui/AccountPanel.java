package com.ryurex.flipper.ui;

import com.ryurex.flipper.auth.AuthService;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.GridLayout;
import java.util.List;
import javax.swing.ButtonGroup;
import javax.swing.JPanel;
import javax.swing.JToggleButton;

/** Logged-in card: account header, then a tab bar (Flips, Tracking) over the active tab. */
class AccountPanel extends JPanel
{
	private final List<Tab> tabs;
	private final CardLayout tabCards = new CardLayout();
	private final JPanel tabBody = new JPanel(tabCards);
	private Tab active;
	private final java.util.Map<Tab, JToggleButton> buttons = new java.util.HashMap<>();
	/** Tabs that still show prices of the other economy (main game / Hardcore): they reload as soon as they open. */
	private final java.util.Set<Tab> staleForWorld = new java.util.HashSet<>();

	AccountPanel(AuthService auth, List<Tab> tabs)
	{
		this.tabs = tabs;
		setLayout(new BorderLayout(0, Theme.GAP));
		Theme.surface(this, Theme.BG);

		// The account name, role and link status live in the Settings tab now, so the tabs get the whole panel.
		JPanel bar = new JPanel(new GridLayout(0, 4, 3, 3));
		Theme.surface(bar, Theme.BG);
		ButtonGroup group = new ButtonGroup();
		Theme.surface(tabBody, Theme.BG);
		for (Tab t : tabs)
		{
			JToggleButton b = new Theme.RoundToggle(t.title());
			b.addActionListener(e -> show(t));
			group.add(b);
			bar.add(b);
			buttons.put(t, b);
			tabBody.add(t.view(), t.title());
			if (active == null)
			{
				active = t;
				b.setSelected(true);
			}
		}

		Cards.opener = this::openItem;
		JPanel top = new JPanel(new BorderLayout(0, Theme.GAP));
		Theme.surface(top, Theme.BG);
		top.add(bar, BorderLayout.SOUTH);
		add(top, BorderLayout.NORTH);
		add(tabBody, BorderLayout.CENTER);
	}

	/** Title of the tab on screen (kept when the tab list is rebuilt). */
	String activeTitle()
	{
		return active == null ? "" : active.title();
	}

	/** Shows the tab with this title if there is one; does nothing otherwise. */
	void select(String title)
	{
		for (Tab t : tabs)
		{
			if (t.title().equals(title))
			{
				active = t;
				buttons.get(t).setSelected(true);
				tabCards.show(tabBody, title);
				return;
			}
		}
	}

	/** Row clicked anywhere: jump to the Item tab and load that item. */
	public void openItem(int id, String itemLabel)
	{
		Tab from = active;
		for (Tab t : tabs)
		{
			if (t instanceof ItemTab)
			{
				ItemTab item = (ItemTab) t;
				item.showItem(id, itemLabel);
				// keep a way back, unless we are already on the Item tab
				item.setBack(from == null || from == t ? "" : from.title(), from == null || from == t ? null : () ->
				{
					active = from;
					buttons.get(from).setSelected(true);
					tabCards.show(tabBody, from.title());
				});
				buttons.get(t).setSelected(true);
				show(t);
				return;
			}
		}
	}

	private void show(Tab t)
	{
		active = t;
		tabCards.show(tabBody, t.title());
		t.refresh(staleForWorld.remove(t));
	}

	/** The player moved between the main game and Hardcore: every tab's prices are for the wrong economy now. */
	void worldChanged()
	{
		staleForWorld.addAll(tabs);
		if (active != null)
		{
			staleForWorld.remove(active);
			active.refresh(true);
		}
	}

	/** Called on the EDT. */
	void refreshActive(boolean force)
	{
		if (active != null)
		{
			active.refresh(force);
		}
	}

}
