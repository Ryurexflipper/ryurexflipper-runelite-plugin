package com.ryurex.flipper.ui;

import com.ryurex.flipper.tracking.FlipLog;
import com.ryurex.flipper.tracking.RecipeBook;
import com.ryurex.flipper.tracking.RecipeFlipLog;
import com.ryurex.flipper.tracking.TradeLog;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.util.ArrayList;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;

/**
 * "Recipe flip +" on a sell offer: pick the recipe (when more than one makes the item), then choose how many items of
 * the sell offer and of each earlier buy offer of the inputs went into this recipe flip, and press Combine!.
 * Offers already used in other recipe flips only offer what is left of them.
 */
final class RecipeCombineWindow
{
	private static JFrame open;

	private RecipeCombineWindow()
	{
	}

	/** One buy offer row in the dialog. */
	private static final class OfferRow
	{
		final TradeLog.Trade trade;
		final JSpinner spinner;

		OfferRow(TradeLog.Trade trade, JSpinner spinner)
		{
			this.trade = trade;
			this.spinner = spinner;
		}

		int qty()
		{
			return spinner == null ? 0 : (Integer) spinner.getValue();
		}
	}

	/** True when at least one recipe makes the sold item, so the button is worth showing. */
	static boolean offered(RecipeBook book, TradeLog.Trade sell)
	{
		return !sell.buy && !book.recipesMaking(sell.itemId).isEmpty();
	}

	static void show(RecipeBook book, TradeLog tradeLog, FlipLog names, TradeLog.Trade sell)
	{
		List<RecipeBook.Recipe> recipes = book.recipesMaking(sell.itemId);
		if (recipes.isEmpty())
		{
			return;
		}
		JFrame f = frame("Recipe flip");
		if (recipes.size() == 1)
		{
			combine(f, book, tradeLog, names, sell, recipes.get(0));
			return;
		}
		JPanel body = body();
		body.add(row(heading("Select a Recipe")));
		body.add(row(Cards.text("Showing " + recipes.size() + " recipes for selling " + name(names, sell.itemId), Theme.MUTED)));
		for (RecipeBook.Recipe r : recipes)
		{
			JButton b = Theme.button(Cards.wrap(parts(r.inputs) + " -> " + parts(r.outputs)), Theme.PANEL_2);
			b.setMaximumSize(new Dimension(Integer.MAX_VALUE, b.getPreferredSize().height));
			b.addActionListener(e -> combine(f, book, tradeLog, names, sell, r));
			body.add(row(b));
		}
		finish(f, body);
	}

	private static void combine(JFrame f, RecipeBook book, TradeLog tradeLog, FlipLog names, TradeLog.Trade sell,
		RecipeBook.Recipe recipe)
	{
		RecipeFlipLog flips = book.recipeFlips();
		JPanel body = body();
		body.add(row(heading(recipe.label.isEmpty() ? "Recipe flip" : recipe.label)));

		// the sell offer
		int outFree = Math.max(0, sell.qty - flips.used(RecipeFlipLog.key(sell)));
		body.add(row(section("Output (sold)")));
		JSpinner outSpin = new JSpinner(new SpinnerNumberModel(outFree, 0, Math.max(outFree, 0), 1));
		body.add(row(offerLine(name(names, sell.itemId) + " · " + Fmt.exact(sell.price) + " each · x" + outFree + "/" + sell.qty,
			outFree > 0 ? outSpin : null, sell.qty)));

		// earlier buy offers of each input
		int outPer = 0;
		for (RecipeBook.Part p : recipe.outputs)
		{
			outPer += p.id == sell.itemId ? Math.max(1, p.qty) : 0;
		}
		outPer = Math.max(1, outPer);
		List<OfferRow> rows = new ArrayList<>();
		for (RecipeBook.Part p : recipe.inputs)
		{
			body.add(row(section("Input: " + Math.max(1, p.qty) + " x " + (p.name.isEmpty() ? name(names, p.id) : p.name))));
			long need = (long) outFree * Math.max(1, p.qty) / outPer;
			int shown = 0;
			for (TradeLog.Trade t : tradeLog.forItem(p.id, sell.account, 500))
			{
				if (!t.buy || t.ts > sell.ts + 60)
				{
					continue;
				}
				int used = flips.used(RecipeFlipLog.key(t));
				int free = Math.max(0, t.qty - used);
				String text = Fmt.exact(t.qty) + " bought at " + Fmt.exact(t.price) + " (" + Fmt.ago(t.ts, System.currentTimeMillis() / 1000) + ")";
				if (free == 0)
				{
					body.add(row(Cards.text(Cards.wrap(text + " · " + used + "/" + t.qty
						+ " items in this offer already used in other recipe flips"), Theme.MUTED)));
					continue;
				}
				int pre = (int) Math.min(free, Math.max(0, need));
				need -= pre;
				JSpinner s = new JSpinner(new SpinnerNumberModel(pre, 0, free, 1));
				rows.add(new OfferRow(t, s));
				body.add(row(offerLine(text + " · " + free + " free", s, t.qty)));
				if (++shown >= 30)
				{
					break;
				}
			}
			if (shown == 0)
			{
				body.add(row(Cards.text("No free buy offers of this item before the sale", Theme.MUTED)));
			}
		}

		body.add(row(section("Unaccounted for GP used in recipe")));
		JTextField extra = new JTextField("0");
		extra.setMaximumSize(new Dimension(Integer.MAX_VALUE, extra.getPreferredSize().height));
		body.add(row(extra));

		JLabel profit = Cards.text(" ", Theme.TEXT);
		profit.setFont(Theme.title());
		body.add(row(profit));
		Runnable update = () ->
		{
			RecipeFlipLog.Flip x = build(recipe, sell, (Integer) outSpin.getValue(), rows, extra.getText());
			profit.setText("Profit " + Fmt.signedExact(x.profit()) + " gp"
				+ (x.outputQty() > 0 ? " (" + Fmt.signedExact(x.profit() / x.outputQty()) + " each)" : ""));
			profit.setForeground(Cards.profitColor(x.profit()));
		};
		outSpin.addChangeListener(e -> update.run());
		for (OfferRow r : rows)
		{
			r.spinner.addChangeListener(e -> update.run());
		}
		extra.getDocument().addDocumentListener(new javax.swing.event.DocumentListener()
		{
			@Override
			public void insertUpdate(javax.swing.event.DocumentEvent e)
			{
				update.run();
			}

			@Override
			public void removeUpdate(javax.swing.event.DocumentEvent e)
			{
				update.run();
			}

			@Override
			public void changedUpdate(javax.swing.event.DocumentEvent e)
			{
				update.run();
			}
		});
		update.run();

		JButton go = Theme.button("Combine!", Theme.ACCENT);
		go.setMaximumSize(new Dimension(Integer.MAX_VALUE, go.getPreferredSize().height));
		go.setEnabled(outFree > 0);
		go.addActionListener(e ->
		{
			RecipeFlipLog.Flip x = build(recipe, sell, (Integer) outSpin.getValue(), rows, extra.getText());
			if (x.outputQty() > 0)
			{
				book.combine(recipe, x);
			}
			f.dispose();
		});
		body.add(row(go));
		finish(f, body);
	}

	/** The recipe flip as the dialog stands now. */
	private static RecipeFlipLog.Flip build(RecipeBook.Recipe recipe, TradeLog.Trade sell, int outQty, List<OfferRow> rows, String extraText)
	{
		RecipeFlipLog.Flip x = new RecipeFlipLog.Flip();
		x.account = sell.account;
		x.recipeKey = recipe.key;
		x.label = recipe.label;
		x.ts = sell.ts;
		x.extraGp = parseGp(extraText);
		x.outputs.add(use(sell, outQty));
		for (OfferRow r : rows)
		{
			if (r.qty() > 0)
			{
				x.inputs.add(use(r.trade, r.qty()));
			}
		}
		return x;
	}

	static long parseGp(String s)
	{
		String digits = s == null ? "" : s.replaceAll("[^0-9]", "");
		if (digits.isEmpty() || digits.length() > 15)
		{
			return 0;
		}
		return Long.parseLong(digits);
	}

	private static RecipeFlipLog.Use use(TradeLog.Trade t, int qty)
	{
		RecipeFlipLog.Use u = new RecipeFlipLog.Use();
		u.offer = RecipeFlipLog.key(t);
		u.itemId = t.itemId;
		u.qty = qty;
		u.price = t.price;
		u.ts = t.ts;
		return u;
	}

	private static String parts(List<RecipeBook.Part> parts)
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

	private static String name(FlipLog names, int id)
	{
		String n = names.name(id);
		return n == null || n.isEmpty() ? "Item " + id : n;
	}

	private static JComponent offerLine(String text, JSpinner spinner, int max)
	{
		JPanel p = new Theme.Round(new BorderLayout(6, 0), Theme.PANEL, true);
		p.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
		p.add(Cards.text(Cards.wrap(text), Theme.TEXT), BorderLayout.CENTER);
		if (spinner != null)
		{
			spinner.setPreferredSize(new Dimension(90, spinner.getPreferredSize().height));
			p.add(spinner, BorderLayout.EAST);
		}
		p.setMaximumSize(new Dimension(Integer.MAX_VALUE, p.getPreferredSize().height + 4));
		JPanel wrap = new JPanel(new GridLayout(1, 1));
		wrap.setOpaque(false);
		wrap.setBorder(BorderFactory.createEmptyBorder(0, 0, 3, 0));
		wrap.add(p);
		wrap.setMaximumSize(new Dimension(Integer.MAX_VALUE, p.getPreferredSize().height + 7));
		return wrap;
	}

	private static JFrame frame(String title)
	{
		if (open != null)
		{
			open.dispose();
		}
		JFrame f = new JFrame(title);
		open = f;
		return f;
	}

	private static JPanel body()
	{
		JPanel body = new JPanel();
		body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
		Theme.surface(body, Theme.BG);
		body.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));
		return body;
	}

	private static void finish(JFrame f, JPanel body)
	{
		f.setContentPane(Theme.scroll(body));
		f.setPreferredSize(new Dimension(460, 560));
		f.pack();
		if (!f.isVisible())
		{
			f.setLocationByPlatform(true);
			f.setVisible(true);
		}
		f.revalidate();
		f.repaint();
	}

	private static JLabel heading(String s)
	{
		JLabel l = Cards.text(s, Theme.GOLD);
		l.setFont(Theme.title().deriveFont(15f));
		l.setBorder(BorderFactory.createEmptyBorder(0, 0, 4, 0));
		return l;
	}

	private static JLabel section(String s)
	{
		JLabel l = Cards.text(s, Theme.GOLD);
		l.setBorder(BorderFactory.createEmptyBorder(8, 0, 2, 0));
		return l;
	}

	private static JComponent row(JComponent c)
	{
		c.setAlignmentX(0f);
		return c;
	}
}
