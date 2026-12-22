package com.ryurex.flipper.ui;

import com.ryurex.flipper.RyurexFlipperConfig;
import com.ryurex.flipper.api.ApiResult;
import com.ryurex.flipper.api.IntelPage;
import com.ryurex.flipper.api.RyurexApiClient;
import com.ryurex.flipper.tracking.RecipeBook;
import com.ryurex.flipper.tracking.SkillBoard;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.ScrollPaneConstants;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/** The website's Intelligence page: potions, potion decants, saplings, sets, crafting, high alch and herblore by profit. */
class IntelligenceTab implements Tab
{
	private static final String PATH = "api/v1/plugin/intelligence";
	private static final DateTimeFormatter HHMM = DateTimeFormatter.ofPattern("HH:mm");
	private static final int PAGE = 15;

	private static final String[] TAB_LABELS = {"Potions", "Potion Decant", "Saplings", "Sets and godswords", "Crafting", "High alch",
		"Herblore"};
	private static final String[] TAB_VALUES = {"potions", "decants", "saplings", "sets", "crafting", "alch", "herblore"};
	/** What the profit number means on each tab. */
	private static final String[] PROFIT_WORDS = {"per potion batch", "over 4 hours", "per sapling batch", "per set", "per craft",
		"per alch", "per potion"};

	private final RyurexApiClient api;
	private final IconCache items;
	private final RecipeBook recipes;
	private final SkillBoard skills;
	private final UiState ui;
	/** Minimum profit and ROI text per menu, so each menu keeps its own. */
	private final String[] profitByTab = new String[TAB_VALUES.length];
	private final String[] roiByTab = new String[TAB_VALUES.length];
	private int shownTab;
	private boolean restoring;
	private final JPanel root = new JPanel(new BorderLayout(0, 4));
	private final JComboBox<String> category = new JComboBox<>(TAB_LABELS);
	private final JTextField minProfit = new JTextField();
	private final JTextField minRoi = new JTextField();
	private final JPanel list = new JPanel();
	private final JLabel status = Cards.text(" ", Theme.MUTED);
	private final JButton prev = Theme.button("Prev", Theme.PANEL_2);
	private final JButton next = Theme.button("Next", Theme.PANEL_2);
	private final Timer debounce;

	private int offset;
	private int total;
	private boolean inFlight;
	private long loadedAtMs;
	private final RyurexFlipperConfig config;
	

	IntelligenceTab(RyurexApiClient api, IconCache items, RecipeBook recipes, SkillBoard skills, UiState ui, RyurexFlipperConfig config)
	{
		this.config = config;
		this.ui = ui;
		this.skills = skills;
		this.recipes = recipes;
		this.api = api;
		this.items = items;
		Theme.surface(root, Theme.BG);

		category.setBackground(Theme.INPUT);
		category.setForeground(Theme.TEXT);
		category.setFont(Theme.body());
		for (JTextField f : new JTextField[]{minProfit, minRoi})
		{
			DashboardTab.style(f);
		}
		minProfit.setToolTipText("Minimum profit, e.g. 50k or 1.5m");
		minRoi.setToolTipText("Minimum return in percent");

		JPanel numbers = new JPanel(new GridLayout(1, 2, 4, 0));
		Theme.surface(numbers, Theme.BG);
		numbers.add(labelled("Min profit (this menu)", minProfit));
		numbers.add(labelled("Min ROI % (this menu)", minRoi));

		JPanel controls = new JPanel();
		controls.setLayout(new BoxLayout(controls, BoxLayout.Y_AXIS));
		Theme.surface(controls, Theme.BG);
		controls.add(pad(category));
		controls.add(pad(numbers));
		controls.add(status);
		root.add(controls, BorderLayout.NORTH);

		list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
		Theme.surface(list, Theme.BG);
		JScrollPane scroll = Theme.scroll(list);
		root.add(scroll, BorderLayout.CENTER);

		JPanel pager = new JPanel(new GridLayout(1, 2, 4, 0));
		Theme.surface(pager, Theme.BG);
		pager.add(prev);
		pager.add(next);
		root.add(pager, BorderLayout.SOUTH);

		debounce = new Timer(450, e ->
		{
			profitByTab[shownTab] = minProfit.getText();
			roiByTab[shownTab] = minRoi.getText();
			saveState();
			offset = 0;
			refresh(true);
		});
		debounce.setRepeats(false);
		DocumentListener typed = new DocumentListener()
		{
			@Override
			public void insertUpdate(DocumentEvent e)
			{
				debounce.restart();
			}

			@Override
			public void removeUpdate(DocumentEvent e)
			{
				debounce.restart();
			}

			@Override
			public void changedUpdate(DocumentEvent e)
			{
				debounce.restart();
			}
		};
		for (JTextField f : new JTextField[]{minProfit, minRoi})
		{
			f.getDocument().addDocumentListener(typed);
		}
		category.addActionListener(e ->
		{
			if (restoring)
			{
				return;
			}
			profitByTab[shownTab] = minProfit.getText();
			roiByTab[shownTab] = minRoi.getText();
			shownTab = category.getSelectedIndex();
			showMinimums();
			saveState();
			offset = 0;
			refresh(true);
		});
		ui.whenReady(() -> javax.swing.SwingUtilities.invokeLater(this::restore));
		prev.addActionListener(e ->
		{
			offset = Math.max(0, offset - PAGE);
			refresh(true);
		});
		next.addActionListener(e ->
		{
			if (offset + PAGE < total)
			{
				offset += PAGE;
				refresh(true);
			}
		});
		updatePager();
	}

	private void showMinimums()
	{
		restoring = true;
		minProfit.setText(profitByTab[shownTab] == null ? "" : profitByTab[shownTab]);
		minRoi.setText(roiByTab[shownTab] == null ? "" : roiByTab[shownTab]);
		restoring = false;
	}

	private void saveState()
	{
		Map<String, String> m = new LinkedHashMap<>();
		m.put("tab", String.valueOf(shownTab));
		for (int i = 0; i < TAB_VALUES.length; i++)
		{
			m.put("p" + i, profitByTab[i] == null ? "" : profitByTab[i]);
			m.put("r" + i, roiByTab[i] == null ? "" : roiByTab[i]);
		}
		ui.put("intel", m);
	}

	private void restore()
	{
		Map<String, String> m = ui.get("intel");
		if (m.isEmpty())
		{
			return;
		}
		for (int i = 0; i < TAB_VALUES.length; i++)
		{
			profitByTab[i] = m.getOrDefault("p" + i, "");
			roiByTab[i] = m.getOrDefault("r" + i, "");
		}
		restoring = true;
		try
		{
			shownTab = Math.max(0, Math.min(TAB_VALUES.length - 1, Integer.parseInt(m.getOrDefault("tab", "0"))));
			category.setSelectedIndex(shownTab);
			showMinimums();
		}
		catch (NumberFormatException e)
		{
			shownTab = 0;
		}
		finally
		{
			restoring = false;
		}
		offset = 0;
		refresh(true);
	}

	private static JComponent pad(JComponent c)
	{
		JPanel p = new JPanel(new BorderLayout());
		Theme.surface(p, Theme.BG);
		p.setBorder(BorderFactory.createEmptyBorder(0, 0, 3, 0));
		p.add(c, BorderLayout.CENTER);
		p.setAlignmentX(0f);
		return p;
	}

	private static JComponent labelled(String label, JTextField f)
	{
		JPanel p = new JPanel(new BorderLayout());
		Theme.surface(p, Theme.BG);
		p.add(Cards.text(label, Theme.MUTED), BorderLayout.NORTH);
		p.add(f, BorderLayout.CENTER);
		return p;
	}

	@Override
	public String title()
	{
		return "Intel";
	}

	@Override
	public JComponent view()
	{
		return root;
	}

	private Map<String, String> query()
	{
		Map<String, String> m = new LinkedHashMap<>();
		m.put("tab", TAB_VALUES[category.getSelectedIndex()]);
		Long p = Fmt.parseGp(minProfit.getText());
		if (p != null && p > 0)
		{
			m.put("min_profit", String.valueOf(p));
		}
		try
		{
			String roi = minRoi.getText().trim();
			if (!roi.isEmpty())
			{
				m.put("min_roi", String.valueOf(Double.parseDouble(roi)));
			}
		}
		catch (NumberFormatException e)
		{
			// ignore a half-typed number
		}
		m.put("offset", String.valueOf(offset));
		m.put("limit", String.valueOf(PAGE));
		String shareTab = TAB_VALUES[category.getSelectedIndex()];
		if (("potions".equals(shareTab) || "decants".equals(shareTab)) && config.potionShare() != 10)
		{
			m.put("share", String.valueOf(config.potionShare()));
		}
		return m;
	}

	@Override
	public void refresh(boolean force)
	{
		if (inFlight || (!force && System.currentTimeMillis() - loadedAtMs < 20_000))
		{
			return;
		}
		Map<String, String> q = query();
		final String key = q.toString();
		inFlight = true;
		status.setText("Loading...");
		api.get(PATH, q, "", IntelPage.class, r -> Edt.run(() -> onResult(key, r)));
	}

	private void onResult(String sentKey, ApiResult<IntelPage> r)
	{
		inFlight = false;
		if (!sentKey.equals(query().toString()))
		{
			refresh(true);
			return;
		}
		if (!r.isOk())
		{
			status.setForeground(Theme.WARN);
			status.setText(r.getMessage().isEmpty() ? "Could not load" : r.getMessage());
			return;
		}
		loadedAtMs = System.currentTimeMillis();
		IntelPage page = r.getValue();
		total = page.getTotal();
		list.removeAll();
		int idx = category.getSelectedIndex();
		for (IntelPage.Row row : page.getRows())
		{
			list.add(card(row, PROFIT_WORDS[idx]));
		}
		list.revalidate();
		list.repaint();
		status.setForeground(Theme.MUTED);
		status.setText(total == 0 ? "Nothing matches"
			: (offset + 1) + "-" + Math.min(offset + PAGE, total) + " of " + total + " · " + LocalTime.now().format(HHMM));
		updatePager();
	}

	private JPanel card(IntelPage.Row r, String profitWord)
	{
		String title = r.getLabel().isEmpty() ? r.getName() : r.getLabel();
		JLabel badge = Cards.text(Fmt.signedGp(r.getProfit()), Cards.profitColor(r.getProfit()));
		// full amounts, as typed into the Grand Exchange, on their own line so they are never cut short
		JLabel prices = Cards.text("Buy " + Fmt.exact(r.getBuy()) + " > Sell " + Fmt.exact(r.getSell()), Theme.MUTED);
		JLabel roi = Cards.text(Fmt.pct(r.getRoi()), Cards.trendColor(r.getTrend()));
		JLabel lvl = Cards.text(" ", Theme.MUTED);
		lvl.setHorizontalAlignment(javax.swing.SwingConstants.RIGHT);
		IntelPage.Requirement need = r.getRequires();
		String needLine = null;
		if (need != null && need.getLevel() > 0)
		{
			SkillBoard.Fit fit = skills.fit(need.getSkill(), need.getLevel());
			lvl.setText("Lvl: " + need.getLevel());
			lvl.setToolTipText(need.getSkill());
			lvl.setForeground(fit == SkillBoard.Fit.MET ? Theme.OK
				: fit == SkillBoard.Fit.BOOSTABLE ? Theme.WARN
				: fit == SkillBoard.Fit.SHORT ? Theme.BAD : Theme.MUTED);
			needLine = skills.describe(need.getSkill(), need.getLevel());
		}
		String tip = "<html>" + ConnectPanel.escape(title)
			+ (needLine == null ? "" : "<br>" + ConnectPanel.escape(needLine))
			+ "<br>Buy " + Fmt.exact(r.getBuy()) + " · Sell " + Fmt.exact(r.getSell())
			+ "<br>Profit " + Fmt.signedExact(r.getProfit()) + " " + profitWord + " (after 2% GE tax)"
			+ "<br>" + ConnectPanel.escape(r.getNote())
			+ "<br>Trend: " + r.getTrend()
			+ "<br>Click to see the recipe and prices</html>";

		// the recipe sits under the row and opens on a left click
		JPanel recipe = new JPanel();
		recipe.setLayout(new BoxLayout(recipe, BoxLayout.Y_AXIS));
		Theme.surface(recipe, Theme.PANEL_2);
		recipe.setBorder(BorderFactory.createEmptyBorder(3, 6, 4, 6));
		for (String step : r.getSteps())
		{
			JLabel l = Cards.text("<html>" + ConnectPanel.escape(step) + "</html>", Theme.TEXT);
			l.setAlignmentX(0f);
			recipe.add(l);
		}
		if (needLine != null)
		{
			JLabel req = Cards.text("<html>" + ConnectPanel.escape(needLine) + "</html>", roi.getForeground());
			req.setAlignmentX(0f);
			recipe.add(req);
		}
		JLabel net = Cards.text("Profit " + Fmt.signedExact(r.getProfit()) + " " + profitWord + " after tax",
			Cards.profitColor(r.getProfit()));
		net.setAlignmentX(0f);
		recipe.add(net);
		for (IntelPage.Part part : r.getItems())
		{
			JButton b = Theme.button("Stats: " + part.getName(), Theme.PANEL);
			b.setAlignmentX(0f);
			b.addActionListener(e -> Cards.opener.accept(part.getId(), part.getName()));
			recipe.add(b);
		}
		if (!r.getInputs().isEmpty() && !r.getOutputs().isEmpty())
		{
			String recipeKey = TAB_VALUES[category.getSelectedIndex()] + ":" + r.getKey();
			JButton track = Theme.button(recipes.tracking(recipeKey) ? "Watching: click to stop" : "Watch this recipe", Theme.PANEL);
			track.setAlignmentX(0f);
			track.setToolTipText("Keeps this recipe on your Tracking > Recipes list. Recipes you actually trade are added there on their own.");
			track.addActionListener(e ->
			{
				if (recipes.tracking(recipeKey))
				{
					recipes.untrack(recipeKey);
					track.setText("Watch this recipe");
				}
				else
				{
					recipes.track(recipeKey, title, toParts(r.getInputs()), toParts(r.getOutputs()));
					track.setText("Watching: click to stop");
				}
			});
			recipe.add(track);
			// quick convert: enter how many runs, see cost, revenue after tax and profit
			javax.swing.JTextField runs = new javax.swing.JTextField("1", 6);
			JLabel calc = Cards.text(" ", Theme.MUTED);
			Runnable update = () ->
			{
				Long n = Fmt.parseGp(runs.getText());
				if (n == null || n <= 0)
				{
					n = 1L;
				}
				long cost = n * r.getBuy();
				long profit = n * r.getProfit();
				calc.setText("<html>Cost " + Fmt.exact(cost) + "<br>Revenue after tax " + Fmt.exact(cost + profit)
					+ "<br>Profit " + Fmt.signedExact(profit) + "</html>");
				calc.setForeground(Cards.profitColor(profit));
			};
			runs.getDocument().addDocumentListener(new javax.swing.event.DocumentListener()
			{
				public void insertUpdate(javax.swing.event.DocumentEvent e) { update.run(); }
				public void removeUpdate(javax.swing.event.DocumentEvent e) { update.run(); }
				public void changedUpdate(javax.swing.event.DocumentEvent e) { update.run(); }
			});
			JPanel row = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 4, 0));
			row.setOpaque(false);
			row.setAlignmentX(0f);
			row.add(Cards.text("Runs", Theme.MUTED));
			row.add(runs);
			recipe.add(row);
			calc.setAlignmentX(0f);
			recipe.add(calc);
			update.run();
		}
		recipe.setVisible(false);

		JPanel[] holder = new JPanel[1];
		JPanel card = Cards.itemCard(items, r.getItemId(), title, badge, roi, lvl, prices, tip, () ->
		{
			recipe.setVisible(!recipe.isVisible());
			holder[0].revalidate();
			holder[0].repaint();
		});
		JPanel box = new JPanel();
		box.setLayout(new BoxLayout(box, BoxLayout.Y_AXIS));
		Theme.surface(box, Theme.BG);
		holder[0] = box;
		card.setAlignmentX(0f);
		recipe.setAlignmentX(0f);
		box.add(card);
		box.add(recipe);
		return box;
	}

	private static java.util.List<RecipeBook.Part> toParts(java.util.List<IntelPage.Part> in)
	{
		java.util.List<RecipeBook.Part> out = new java.util.ArrayList<>();
		for (IntelPage.Part p : in)
		{
			RecipeBook.Part q = new RecipeBook.Part();
			q.id = p.getId();
			q.name = p.getName();
			q.qty = Math.max(1, p.getQty());
			out.add(q);
		}
		return out;
	}

	private void updatePager()
	{
		prev.setEnabled(offset > 0);
		next.setEnabled(offset + PAGE < total);
	}
}
