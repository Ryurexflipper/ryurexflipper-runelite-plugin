package com.ryurex.flipper.ui;

import com.ryurex.flipper.api.MarketPage;
import com.ryurex.flipper.api.MarketRow;
import com.ryurex.flipper.api.RyurexApiClient;
import com.ryurex.flipper.tracking.RecipeBook;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;

/**
 * Custom Recipe Manager: your own recipes (Input -> Output), with Add, Edit and Delete, search, sort and direction.
 * A custom recipe is a followed recipe with key "custom:...", so "Recipe flip +" offers it like any other.
 * Items are picked by name through the Ryurex market search.
 */
final class RecipeManagerWindow
{
	private static JFrame open;
	private static final String[] SORTS = {"Name", "Input count", "Output count", "Newest"};

	private RecipeManagerWindow()
	{
	}

	static void show(RecipeBook book, RyurexApiClient api, UiState ui)
	{
		if (open != null)
		{
			open.dispose();
		}
		JFrame f = new JFrame("Custom Recipe Manager");
		open = f;
		JPanel root = new JPanel(new BorderLayout(0, 6));
		Theme.surface(root, Theme.BG);
		root.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));

		JTextField search = new JTextField();
		search.setToolTipText("Search recipes by item name");
		JComboBox<String> sort = new JComboBox<>(SORTS);
		JComboBox<String> dir = new JComboBox<>(new String[]{"Ascending", "Descending"});
		// remembered default sort option and direction
		Map<String, String> saved = ui.get("recipeManager");
		sort.setSelectedIndex(Math.max(0, Math.min(SORTS.length - 1, parseInt(saved.get("sort")))));
		dir.setSelectedIndex("desc".equals(saved.get("dir")) ? 1 : 0);
		Runnable remember = () ->
		{
			Map<String, String> m = new LinkedHashMap<>();
			m.put("sort", Integer.toString(sort.getSelectedIndex()));
			m.put("dir", dir.getSelectedIndex() == 1 ? "desc" : "asc");
			ui.put("recipeManager", m);
		};
		JPanel top = new JPanel(new GridLayout(2, 1, 0, 4));
		top.setOpaque(false);
		JPanel tools = new JPanel(new GridLayout(1, 3, 4, 0));
		tools.setOpaque(false);
		JButton add = Theme.button("Add Recipe", Theme.ACCENT);
		tools.add(add);
		tools.add(sort);
		tools.add(dir);
		top.add(search);
		top.add(tools);
		root.add(top, BorderLayout.NORTH);

		JPanel list = new JPanel();
		list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
		Theme.surface(list, Theme.BG);
		root.add(Theme.scroll(list), BorderLayout.CENTER);

		Runnable render = new Runnable()
		{
			@Override
			public void run()
			{
				list.removeAll();
				List<RecipeBook.Recipe> rows = filter(book.snapshot(), search.getText(), sort.getSelectedIndex(), dir.getSelectedIndex() == 1);
				if (rows.isEmpty())
				{
					list.add(Cards.text(Cards.wrap("No custom recipes yet. Press Add Recipe to make one, for example 1 Dragonfruit tree seed "
						+ "-> 1 Dragonfruit sapling."), Theme.MUTED));
				}
				for (RecipeBook.Recipe r : rows)
				{
					JPanel card = new Theme.Round(new BorderLayout(4, 0), Theme.PANEL, true);
					card.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
					card.add(Cards.text(Cards.wrap(text(r.inputs) + " -> " + text(r.outputs)), Theme.TEXT), BorderLayout.CENTER);
					JPanel btns = new JPanel(new GridLayout(1, 2, 3, 0));
					btns.setOpaque(false);
					JButton edit = Theme.button("Edit", Theme.PANEL_2);
					JButton del = Theme.button("Delete", Theme.PANEL_2);
					edit.addActionListener(e -> editor(f, book, api, r, this));
					del.addActionListener(e ->
					{
						book.untrack(r.key);
						run();
					});
					btns.add(edit);
					btns.add(del);
					card.add(btns, BorderLayout.EAST);
					card.setAlignmentX(0f);
					card.setMaximumSize(new Dimension(Integer.MAX_VALUE, card.getPreferredSize().height + 4));
					list.add(card);
					list.add(javax.swing.Box.createVerticalStrut(3));
				}
				list.revalidate();
				list.repaint();
			}
		};
		add.addActionListener(e -> editor(f, book, api, null, render));
		sort.addActionListener(e ->
		{
			remember.run();
			render.run();
		});
		dir.addActionListener(e ->
		{
			remember.run();
			render.run();
		});
		search.getDocument().addDocumentListener(new javax.swing.event.DocumentListener()
		{
			@Override
			public void insertUpdate(javax.swing.event.DocumentEvent e)
			{
				render.run();
			}

			@Override
			public void removeUpdate(javax.swing.event.DocumentEvent e)
			{
				render.run();
			}

			@Override
			public void changedUpdate(javax.swing.event.DocumentEvent e)
			{
				render.run();
			}
		});
		render.run();

		f.setContentPane(root);
		f.setPreferredSize(new Dimension(480, 560));
		f.pack();
		f.setLocationByPlatform(true);
		f.setVisible(true);
	}

	/** Custom recipes matching the search, sorted. Pure so it can be tested. */
	static List<RecipeBook.Recipe> filter(List<RecipeBook.Recipe> all, String q, int sortIdx, boolean desc)
	{
		String needle = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
		List<RecipeBook.Recipe> out = new ArrayList<>();
		for (RecipeBook.Recipe r : all)
		{
			if (!r.key.startsWith("custom:"))
			{
				continue;
			}
			String hay = (text(r.inputs) + " " + text(r.outputs) + " " + r.label).toLowerCase(Locale.ROOT);
			if (needle.isEmpty() || hay.contains(needle))
			{
				out.add(r);
			}
		}
		Comparator<RecipeBook.Recipe> c;
		switch (sortIdx)
		{
			case 1:
				c = Comparator.comparingInt(r -> r.inputs.size());
				break;
			case 2:
				c = Comparator.comparingInt(r -> r.outputs.size());
				break;
			case 3:
				c = Comparator.comparingLong(r -> r.since);
				break;
			default:
				c = Comparator.comparing(r -> text(r.outputs).toLowerCase(Locale.ROOT));
		}
		out.sort(desc ? c.reversed() : c);
		return out;
	}

	private static int parseInt(String s)
	{
		try
		{
			return s == null ? 0 : Integer.parseInt(s);
		}
		catch (NumberFormatException e)
		{
			return 0;
		}
	}

	static String text(List<RecipeBook.Part> parts)
	{
		StringBuilder sb = new StringBuilder();
		for (RecipeBook.Part p : parts)
		{
			if (sb.length() > 0)
			{
				sb.append(" + ");
			}
			sb.append(Math.max(1, p.qty)).append(" x ").append(p.name.isEmpty() ? "Item " + p.id : p.name);
		}
		return sb.toString();
	}

	/** Add (recipe null) or edit a custom recipe: a list of inputs and outputs, each an item picked by name and a quantity. */
	private static void editor(JFrame owner, RecipeBook book, RyurexApiClient api, RecipeBook.Recipe existing, Runnable after)
	{
		javax.swing.JDialog d = new javax.swing.JDialog(owner, existing == null ? "Add Recipe" : "Edit Recipe", true);
		JPanel body = new JPanel();
		body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
		Theme.surface(body, Theme.BG);
		body.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));

		List<RecipeBook.Part> inputs = copy(existing == null ? new ArrayList<>() : existing.inputs);
		List<RecipeBook.Part> outputs = copy(existing == null ? new ArrayList<>() : existing.outputs);
		JPanel inBox = partBox();
		JPanel outBox = partBox();
		Runnable[] redraw = new Runnable[1];
		redraw[0] = () ->
		{
			fill(inBox, inputs, redraw[0]);
			fill(outBox, outputs, redraw[0]);
			d.pack();
		};

		JTextField q = new JTextField();
		JSpinner qty = new JSpinner(new SpinnerNumberModel(1, 1, 100_000, 1));
		JPanel results = new JPanel(new GridLayout(0, 1, 0, 2));
		results.setOpaque(false);
		JButton find = Theme.button("Search item", Theme.PANEL_2);
		find.addActionListener(e ->
		{
			String text = q.getText().trim();
			if (text.length() < 2)
			{
				return;
			}
			Map<String, String> m = new LinkedHashMap<>();
			m.put("q", text);
			m.put("sort", "volume");
			m.put("window", "latest");
			m.put("limit", "6");
			api.get("api/v1/plugin/market", m, "", MarketPage.class, r -> Edt.run(() ->
			{
				results.removeAll();
				if (!r.isOk() || r.getValue().getRows().isEmpty())
				{
					results.add(Cards.text("Nothing found", Theme.MUTED));
				}
				else
				{
					for (MarketRow row : r.getValue().getRows())
					{
						JPanel line = new JPanel(new GridLayout(1, 3, 3, 0));
						line.setOpaque(false);
						line.add(Cards.text(row.getName(), Theme.TEXT));
						JButton asIn = Theme.button("+ Input", Theme.PANEL_2);
						JButton asOut = Theme.button("+ Output", Theme.PANEL_2);
						asIn.addActionListener(ev ->
						{
							inputs.add(part(row, (Integer) qty.getValue()));
							redraw[0].run();
						});
						asOut.addActionListener(ev ->
						{
							outputs.add(part(row, (Integer) qty.getValue()));
							redraw[0].run();
						});
						line.add(asIn);
						line.add(asOut);
						results.add(line);
					}
				}
				d.pack();
			}));
		});
		JPanel searchRow = new JPanel(new BorderLayout(4, 0));
		searchRow.setOpaque(false);
		searchRow.add(q, BorderLayout.CENTER);
		JPanel right = new JPanel(new GridLayout(1, 2, 3, 0));
		right.setOpaque(false);
		right.add(qty);
		right.add(find);
		searchRow.add(right, BorderLayout.EAST);

		body.add(left(Cards.text("Find an item, set the quantity, then add it as input or output", Theme.MUTED)));
		body.add(left(searchRow));
		body.add(left(results));
		body.add(left(Cards.text("Inputs", Theme.GOLD)));
		body.add(left(inBox));
		body.add(left(Cards.text("Outputs", Theme.GOLD)));
		body.add(left(outBox));
		JButton save = Theme.button("Save recipe", Theme.ACCENT);
		save.addActionListener(e ->
		{
			if (inputs.isEmpty() || outputs.isEmpty())
			{
				return;
			}
			if (existing != null)
			{
				book.untrack(existing.key);
			}
			String key = "custom:" + ids(inputs) + ">" + ids(outputs);
			book.untrack(key);
			book.track(key, "Making " + text(outputs), inputs, outputs);
			d.dispose();
			after.run();
		});
		body.add(left(save));
		redraw[0].run();
		d.setContentPane(body);
		d.setMinimumSize(new Dimension(440, 300));
		d.pack();
		d.setLocationRelativeTo(owner);
		d.setVisible(true);
	}

	private static String ids(List<RecipeBook.Part> parts)
	{
		StringBuilder sb = new StringBuilder();
		for (RecipeBook.Part p : parts)
		{
			sb.append(sb.length() > 0 ? "," : "").append(p.id).append('x').append(Math.max(1, p.qty));
		}
		return sb.toString();
	}

	private static RecipeBook.Part part(MarketRow row, int qty)
	{
		RecipeBook.Part p = new RecipeBook.Part();
		p.id = row.getId();
		p.name = row.getName();
		p.qty = qty;
		return p;
	}

	private static List<RecipeBook.Part> copy(List<RecipeBook.Part> src)
	{
		List<RecipeBook.Part> out = new ArrayList<>();
		for (RecipeBook.Part s : src)
		{
			RecipeBook.Part p = new RecipeBook.Part();
			p.id = s.id;
			p.name = s.name;
			p.qty = s.qty;
			out.add(p);
		}
		return out;
	}

	private static JPanel partBox()
	{
		JPanel p = new JPanel(new GridLayout(0, 1, 0, 2));
		p.setOpaque(false);
		return p;
	}

	private static void fill(JPanel box, List<RecipeBook.Part> parts, Runnable redraw)
	{
		box.removeAll();
		if (parts.isEmpty())
		{
			box.add(Cards.text("None yet", Theme.MUTED));
		}
		for (RecipeBook.Part p : new ArrayList<>(parts))
		{
			JPanel line = new JPanel(new BorderLayout(4, 0));
			line.setOpaque(false);
			line.add(Cards.text(Math.max(1, p.qty) + " x " + (p.name.isEmpty() ? "Item " + p.id : p.name), Theme.TEXT), BorderLayout.CENTER);
			JButton rm = Theme.button("x", Theme.PANEL_2);
			rm.addActionListener(e ->
			{
				parts.remove(p);
				redraw.run();
			});
			line.add(rm, BorderLayout.EAST);
			box.add(line);
		}
		box.revalidate();
	}

	private static JComponent left(JComponent c)
	{
		c.setAlignmentX(0f);
		if (!(c instanceof JLabel))
		{
			c.setMaximumSize(new Dimension(Integer.MAX_VALUE, c.getPreferredSize().height + 200));
		}
		return c;
	}
}
