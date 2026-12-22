package com.ryurex.flipper.ui;

import com.ryurex.flipper.api.ApiResult;
import com.ryurex.flipper.api.MarketPage;
import com.ryurex.flipper.api.MarketRow;
import com.ryurex.flipper.api.RyurexApiClient;
import com.ryurex.flipper.tracking.BlockList;
import com.ryurex.flipper.tracking.Favorites;
import com.ryurex.flipper.tracking.ListIo;
import java.awt.BorderLayout;
import java.awt.GridLayout;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JTextField;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import net.runelite.client.util.Filepath;

/**
 * Favorites and Blocklist in one tab. Each list has search-to-add, import and export (CSV or JSON, merged without
 * duplicates), clear all, a right-click remove, and Sync now with the Ryurex account (the same lists the website
 * and desktop app use).
 */
class ListsTab implements Tab
{
	private static final int SHOWN = 40;

	private final RyurexApiClient api;
	private final IconCache icons;
	private final JPanel root = new JPanel(new BorderLayout());
	private final Pane favoritesPane;
	private final Pane blocklistPane;
	/** Item ids for favourites (the account stores names only); learned from search, import and lookups. */
	private final Map<String, Integer> favoriteIds = new ConcurrentHashMap<>();
	private boolean loadedOnce;

	ListsTab(RyurexApiClient api, IconCache icons, BlockList blocked, Favorites favorites)
	{
		this.api = api;
		this.icons = icons;
		Theme.surface(root, Theme.BG);

		favoritesPane = new Pane("Favorites", "favorites", new Source()
		{
			@Override
			public List<ListIo.Item> items()
			{
				List<ListIo.Item> out = new ArrayList<>();
				for (String n : favorites.sortedNames())
				{
					Integer id = favoriteIds.get(n.toLowerCase(Locale.ROOT));
					out.add(new ListIo.Item(id == null || id < 0 ? 0 : id, n));
				}
				return out;
			}

			@Override
			public ListIo.Merge addAll(List<ListIo.Item> rows)
			{
				for (ListIo.Item r : rows)
				{
					if (r.id > 0 && !r.name.isEmpty())
					{
						favoriteIds.put(r.name.toLowerCase(Locale.ROOT), r.id);
					}
				}
				return favorites.addAll(rows);
			}

			@Override
			public void remove(ListIo.Item item)
			{
				favorites.set(item.name, false, x ->
				{
				});
			}

			@Override
			public void clear()
			{
				favorites.clear();
			}

			@Override
			public void sync(Consumer<String> progress, Consumer<String> done)
			{
				favorites.sync(progress, done);
			}
		}, "Remove");

		blocklistPane = new Pane("Blocklist", "blocklist", new Source()
		{
			@Override
			public List<ListIo.Item> items()
			{
				List<ListIo.Item> out = new ArrayList<>();
				for (Map.Entry<Integer, String> e : blocked.snapshot().entrySet())
				{
					out.add(new ListIo.Item(e.getKey(), e.getValue().isEmpty() ? "Item " + e.getKey() : e.getValue()));
				}
				return out;
			}

			@Override
			public ListIo.Merge addAll(List<ListIo.Item> rows)
			{
				return blocked.addAll(rows);
			}

			@Override
			public void remove(ListIo.Item item)
			{
				blocked.unblock(item.id);
			}

			@Override
			public void clear()
			{
				blocked.clear();
			}

			@Override
			public void sync(Consumer<String> progress, Consumer<String> done)
			{
				blocked.sync(progress, done);
			}
		}, "Unblock");

		JPanel body = new JPanel();
		body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
		Theme.surface(body, Theme.BG);
		body.add(new Section("Favorites", favoritesPane.view));
		body.add(new Section("Blocklist", blocklistPane.view));
		root.add(Theme.scroll(body), BorderLayout.CENTER);
		// the favourites copy is filled from the account when the tab first opens
		this.favorites = favorites;
	}

	private final Favorites favorites;

	@Override
	public String title()
	{
		return "Lists";
	}

	@Override
	public JComponent view()
	{
		return root;
	}

	@Override
	public void refresh(boolean force)
	{
		if (!loadedOnce || force)
		{
			loadedOnce = true;
			favorites.refresh(() -> Edt.run(() ->
			{
				favoritesPane.render();
				blocklistPane.render();
			}));
		}
		else
		{
			favoritesPane.render();
			blocklistPane.render();
		}
	}

	/** What a list needs from its store. */
	private interface Source
	{
		List<ListIo.Item> items();

		ListIo.Merge addAll(List<ListIo.Item> rows);

		void remove(ListIo.Item item);

		void clear();

		void sync(Consumer<String> progress, Consumer<String> done);
	}

	/** One list: search-to-add, buttons, filter and rows. */
	private final class Pane
	{
		final JPanel view = new JPanel();
		private final String noun;
		private final String file;
		private final Source source;
		private final String removeWord;
		private final JTextField search = new JTextField();
		private final JTextField filter = new JTextField();
		private final JPanel results = new JPanel();
		private final JPanel rows = new JPanel();
		private final JLabel status = Cards.text(" ", Theme.MUTED);
		private final JLabel count = Cards.text(" ", Theme.MUTED);
		private final Timer searchDelay;
		private int searchToken;
		private int lookupsPending;

		Pane(String noun, String file, Source source, String removeWord)
		{
			this.noun = noun;
			this.file = file;
			this.source = source;
			this.removeWord = removeWord;
			view.setLayout(new BoxLayout(view, BoxLayout.Y_AXIS));
			view.setOpaque(false);

			DashboardTab.style(search);
			search.setToolTipText("Search an item by name, click a result to add it");
			DashboardTab.style(filter);
			filter.setToolTipText("Filter the list below by name");
			results.setLayout(new BoxLayout(results, BoxLayout.Y_AXIS));
			results.setOpaque(false);
			rows.setLayout(new BoxLayout(rows, BoxLayout.Y_AXIS));
			rows.setOpaque(false);

			view.add(left(Cards.text("Add item", Theme.MUTED)));
			view.add(left(search));
			view.add(left(results));

			JPanel buttons = new JPanel(new GridLayout(2, 2, 4, 4));
			buttons.setOpaque(false);
			JButton imp = Theme.button("Import", Theme.PANEL_2);
			imp.setToolTipText("Import a .csv (item_id,name) or .json file. New items are added, duplicates are skipped.");
			imp.addActionListener(e -> doImport());
			JButton exp = Theme.button("Export", Theme.PANEL_2);
			exp.setToolTipText("Save the list as .csv (default) or .json, depending on the file type you pick");
			exp.addActionListener(e -> doExport());
			JButton clear = Theme.button("Clear all", Theme.PANEL_2);
			clear.setToolTipText("Remove every item from this list, here and on your account");
			clear.addActionListener(e -> doClear());
			JButton syncNow = Theme.button("Sync now", Theme.ACCENT);
			syncNow.setToolTipText("Merge with your Ryurex account, then send this list so the website and desktop app match");
			syncNow.addActionListener(e -> doSync(syncNow));
			buttons.add(imp);
			buttons.add(exp);
			buttons.add(clear);
			buttons.add(syncNow);
			view.add(left(buttons));
			view.add(left(status));
			view.add(left(count));
			view.add(left(filter));
			view.add(left(rows));

			searchDelay = new Timer(400, e -> runSearch());
			searchDelay.setRepeats(false);
			DocumentListener typed = new DocumentListener()
			{
				@Override
				public void insertUpdate(DocumentEvent e)
				{
					searchDelay.restart();
				}

				@Override
				public void removeUpdate(DocumentEvent e)
				{
					searchDelay.restart();
				}

				@Override
				public void changedUpdate(DocumentEvent e)
				{
					searchDelay.restart();
				}
			};
			search.getDocument().addDocumentListener(typed);
			filter.getDocument().addDocumentListener(new DocumentListener()
			{
				@Override
				public void insertUpdate(DocumentEvent e)
				{
					render();
				}

				@Override
				public void removeUpdate(DocumentEvent e)
				{
					render();
				}

				@Override
				public void changedUpdate(DocumentEvent e)
				{
					render();
				}
			});
		}

		private JComponent left(JComponent c)
		{
			JPanel p = new JPanel(new BorderLayout());
			p.setOpaque(false);
			p.setBorder(javax.swing.BorderFactory.createEmptyBorder(2, 0, 2, 0));
			p.add(c, BorderLayout.CENTER);
			p.setAlignmentX(0f);
			return p;
		}

		private void say(String text, boolean warn)
		{
			status.setForeground(warn ? Theme.WARN : Theme.MUTED);
			status.setText(Cards.wrap(text));
		}

		void render()
		{
			List<ListIo.Item> all = source.items();
			String q = filter.getText().trim().toLowerCase(Locale.ROOT);
			rows.removeAll();
			int shown = 0;
			int matching = 0;
			for (ListIo.Item it : all)
			{
				if (!q.isEmpty() && !it.name.toLowerCase(Locale.ROOT).contains(q))
				{
					continue;
				}
				matching++;
				if (shown < SHOWN)
				{
					rows.add(row(it));
					shown++;
				}
			}
			count.setText(all.size() + " " + noun.toLowerCase(Locale.ROOT)
				+ (matching > shown ? " · showing " + shown + " of " + matching + ", filter to find more" : ""));
			rows.revalidate();
			rows.repaint();
			resolveMissingIds(all);
		}

		private JPanel row(ListIo.Item it)
		{
			JPanel card = Cards.itemCard(icons, it.id, it.name, null, Cards.text(it.id > 0 ? "#" + it.id : " ", Theme.MUTED),
				Cards.text(" ", Theme.MUTED), "Click to open, right-click to " + removeWord.toLowerCase(Locale.ROOT),
				() ->
				{
					if (it.id > 0)
					{
						Cards.opener.accept(it.id, it.name);
					}
				});
			card.addMouseListener(new java.awt.event.MouseAdapter()
			{
				@Override
				public void mousePressed(java.awt.event.MouseEvent e)
				{
					maybePopup(e);
				}

				@Override
				public void mouseReleased(java.awt.event.MouseEvent e)
				{
					maybePopup(e);
				}

				private void maybePopup(java.awt.event.MouseEvent e)
				{
					if (!e.isPopupTrigger() && !javax.swing.SwingUtilities.isRightMouseButton(e))
					{
						return;
					}
					JPopupMenu menu = new JPopupMenu();
					JMenuItem remove = new JMenuItem(removeWord + " " + it.name);
					remove.addActionListener(a ->
					{
						source.remove(it);
						render();
						say(removeWord + "d " + it.name, false);
					});
					menu.add(remove);
					menu.show(e.getComponent(), e.getX(), e.getY());
				}
			});
			return card;
		}

		/** Favourites only have names: look up ids (for icons) for the rows on screen, once per name. */
		private void resolveMissingIds(List<ListIo.Item> all)
		{
			if (source == null || !"favorites".equals(file) || lookupsPending > 0)
			{
				return;
			}
			int asked = 0;
			for (ListIo.Item it : all)
			{
				if (it.id > 0 || asked >= SHOWN || favoriteIds.containsKey(it.name.toLowerCase(Locale.ROOT)))
				{
					continue;
				}
				final String key = it.name.toLowerCase(Locale.ROOT);
				asked++;
				lookupsPending++;
				Map<String, String> m = new LinkedHashMap<>();
				m.put("q", it.name);
				m.put("limit", "5");
				m.put("window", "latest");
				api.get("api/v1/plugin/market", m, "", MarketPage.class, r -> Edt.run(() ->
				{
					int found = 0;
					if (r.isOk() && r.getValue() != null)
					{
						for (MarketRow row : r.getValue().getRows())
						{
							if (row.getName() != null && row.getName().toLowerCase(Locale.ROOT).equals(key))
							{
								found = row.getId();
								break;
							}
						}
					}
					// -1 marks "looked up, not found" so it is not asked again
					favoriteIds.put(key, found > 0 ? found : -1);
					if (--lookupsPending == 0)
					{
						renderNoLookup();
					}
				}));
			}
		}

		private void renderNoLookup()
		{
			// redraw with the ids learned; ids of -1 stay hidden
			lookupsPending = 1;
			try
			{
				render();
			}
			finally
			{
				lookupsPending = 0;
			}
		}

		private void runSearch()
		{
			String q = search.getText().trim();
			results.removeAll();
			if (q.length() < 2)
			{
				results.revalidate();
				results.repaint();
				return;
			}
			final int token = ++searchToken;
			Map<String, String> m = new LinkedHashMap<>();
			m.put("q", q);
			m.put("sort", "volume");
			m.put("window", "latest");
			m.put("limit", "5");
			api.get("api/v1/plugin/market", m, "", MarketPage.class, r -> Edt.run(() -> onSearch(token, r)));
		}

		private void onSearch(int token, ApiResult<MarketPage> r)
		{
			if (token != searchToken)
			{
				return;
			}
			results.removeAll();
			if (!r.isOk() || r.getValue() == null)
			{
				say(r.getMessage().isEmpty() ? "Search failed" : r.getMessage(), true);
				return;
			}
			for (MarketRow row : r.getValue().getRows())
			{
				List<ListIo.Item> one = new ArrayList<>();
				one.add(new ListIo.Item(row.getId(), row.getName()));
				results.add(Cards.itemCard(icons, row.getId(), row.getName(), null, Cards.text("Click to add", Theme.MUTED),
					Cards.text(" ", Theme.MUTED), "Add " + row.getName() + " to " + noun.toLowerCase(Locale.ROOT), () ->
					{
						ListIo.Merge m = source.addAll(one);
						say(m.added > 0 ? "Added " + row.getName() : row.getName() + " is already listed", false);
						search.setText("");
						render();
					}));
			}
			if (r.getValue().getRows().isEmpty())
			{
				results.add(Cards.text("No item found", Theme.MUTED));
			}
			results.revalidate();
			results.repaint();
		}

		private void doImport()
		{
			List<Filepath> picked = chooser(false).showDialog(root);
			if (picked == null || picked.isEmpty())
			{
				return;
			}
			Filepath f = picked.get(0);
			say("Importing...", false);
			new Thread(() ->
			{
				try
				{
					StringBuilder sb = new StringBuilder();
					try (java.io.BufferedReader rd = f.openBufferedReader())
					{
						char[] buf = new char[8192];
						int n;
						while ((n = rd.read(buf)) > 0)
						{
							sb.append(buf, 0, n);
						}
					}
					List<ListIo.Item> parsed = ListIo.parse(sb.toString());
					Edt.run(() ->
					{
						if (parsed.isEmpty())
						{
							say("Nothing to import: not a CSV (item_id,name) or JSON list", true);
							return;
						}
						ListIo.Merge m = source.addAll(parsed);
						say("Import done: " + m.summary(), false);
						render();
					});
				}
				catch (java.io.IOException | RuntimeException ex)
				{
					Edt.run(() -> say("Could not read that file", true));
				}
			}, "ryurex-list-import").start();
		}

		private void doExport()
		{
			List<ListIo.Item> all = source.items();
			if (all.isEmpty())
			{
				say("Nothing to export", true);
				return;
			}
			List<Filepath> picked = chooser(true).showDialog(root);
			if (picked == null || picked.isEmpty())
			{
				return;
			}
			Filepath f = picked.get(0);
			boolean json = f.getFileName().toLowerCase(Locale.ROOT).endsWith(".json");
			String text = json ? ListIo.toJson(all) : ListIo.toCsv(all);
			new Thread(() ->
			{
				try
				{
					f.write(text.getBytes(StandardCharsets.UTF_8), java.nio.file.StandardOpenOption.CREATE,
						java.nio.file.StandardOpenOption.TRUNCATE_EXISTING, java.nio.file.StandardOpenOption.WRITE);
					Edt.run(() -> say("Exported " + all.size() + " to " + f.getFileName(), false));
				}
				catch (java.io.IOException | RuntimeException ex)
				{
					Edt.run(() -> say("Could not write that file", true));
				}
			}, "ryurex-list-export").start();
		}

		private Filepath.Chooser chooser(boolean save)
		{
			Filepath.Chooser c = new Filepath.Chooser().setAcceptsFiles()
				.addExtensionFilter("CSV or JSON", "csv", "json")
				.addExtensionFilter("CSV", "csv")
				.addExtensionFilter("JSON", "json");
			if (save)
			{
				c.setIsSave().setDefaultExtension("csv").setFileName(file + ".csv").setDialogTitle("Export " + noun);
			}
			else
			{
				c.setIsOpen().setDialogTitle("Import " + noun);
			}
			return c;
		}

		private void doClear()
		{
			int n = source.items().size();
			if (n == 0)
			{
				say("The list is already empty", false);
				return;
			}
			int answer = JOptionPane.showConfirmDialog(root, "Remove all " + n + " items from " + noun.toLowerCase(Locale.ROOT)
				+ " here and on your account?", "Ryurex Flipper", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
			if (answer != JOptionPane.YES_OPTION)
			{
				return;
			}
			source.clear();
			say("Cleared " + n + " items", false);
			render();
		}

		private void doSync(JButton button)
		{
			button.setEnabled(false);
			say("Syncing...", false);
			source.sync(text -> Edt.run(() -> say(text, false)), summary -> Edt.run(() ->
			{
				say("Synced " + java.time.LocalTime.now().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
					+ " · " + summary, false);
				button.setEnabled(true);
				render();
			}));
		}
	}
}
