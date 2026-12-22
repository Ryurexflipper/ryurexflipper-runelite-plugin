package com.ryurex.flipper.ui;

import com.ryurex.flipper.api.MarketPage;
import com.ryurex.flipper.api.MarketRow;
import com.ryurex.flipper.api.RyurexApiClient;
import com.ryurex.flipper.tracking.AccountBook;
import com.ryurex.flipper.tracking.FlipLog;
import com.ryurex.flipper.tracking.SessionLog;
import com.ryurex.flipper.tracking.TradeLog;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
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
 * Settings > "Add a trade by hand": the fallback when neither the plugin nor the game's history saw a trade, or when
 * you want a different buy price. Item by name, Buy or Sell, quantity, price each and when. A buy sets the cost of the
 * stock you hold; a sell becomes a flip priced with that cost and is uploaded on the next Sync now.
 */
final class ManualTradeWindow
{
	static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
	private static JFrame open;

	private ManualTradeWindow()
	{
	}

	static void show(RyurexApiClient api, TradeLog trades, FlipLog flips, AccountBook accounts)
	{
		if (open != null)
		{
			open.dispose();
		}
		JFrame f = new JFrame("Add a trade by hand");
		open = f;
		JPanel body = new JPanel();
		body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
		Theme.surface(body, Theme.BG);
		body.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));

		int[] itemId = {0};
		JLabel chosen = Cards.text("No item chosen", Theme.MUTED);
		JTextField q = new JTextField();
		JButton find = Theme.button("Search", Theme.PANEL_2);
		JPanel results = new JPanel(new GridLayout(0, 1, 0, 2));
		results.setOpaque(false);
		JTextField price = new JTextField();
		JComboBox<String> side = new JComboBox<>(new String[]{"Buy", "Sell"});
		JSpinner qty = new JSpinner(new SpinnerNumberModel(1, 1, Integer.MAX_VALUE, 1));
		JTextField when = new JTextField(LocalDateTime.now().format(WHEN));
		JLabel status = Cards.text(" ", Theme.MUTED);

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
						JButton pick = Theme.button(row.getName(), Theme.PANEL_2);
						pick.addActionListener(ev ->
						{
							itemId[0] = row.getId();
							chosen.setText(row.getName());
							chosen.setForeground(Theme.GOLD);
							flips.learn(row.getId(), row.getName());
							results.removeAll();
							f.pack();
						});
						results.add(pick);
					}
				}
				f.pack();
			}));
		});

		JPanel searchRow = new JPanel(new BorderLayout(4, 0));
		searchRow.setOpaque(false);
		searchRow.add(q, BorderLayout.CENTER);
		searchRow.add(find, BorderLayout.EAST);
		body.add(left(Cards.text("Item", Theme.GOLD)));
		body.add(left(searchRow));
		body.add(left(results));
		body.add(left(chosen));
		body.add(left(labeled("Side", side)));
		body.add(left(labeled("Quantity", qty)));
		body.add(left(labeled("Price each (gp)", price)));
		body.add(left(labeled("When (yyyy-MM-dd HH:mm)", when)));

		JButton save = Theme.button("Add trade", Theme.ACCENT);
		save.addActionListener(e ->
		{
			long each = RecipeCombineWindow.parseGp(price.getText());
			long ts = parseWhen(when.getText());
			String account = accounts.current();
			if (itemId[0] <= 0 || each <= 0 || ts <= 0)
			{
				status.setForeground(Theme.WARN);
				status.setText(itemId[0] <= 0 ? "Choose an item first" : each <= 0 ? "Enter a price" : "Time not understood");
				return;
			}
			boolean buy = side.getSelectedIndex() == 0;
			int n = (Integer) qty.getValue();
			long cost = buy ? 0 : trades.heldCost(account, itemId[0]);
			trades.addManual(account, itemId[0], buy, n, each, ts);
			if (!buy && cost > 0)
			{
				long tax = SessionLog.tax(itemId[0], each);
				flips.recordManual(account, itemId[0], n, cost, each, (each - tax - cost) * n, ts);
				status.setForeground(Theme.OK);
				status.setText("Sell added as a flip: " + Fmt.signedExact((each - tax - cost) * n) + " (cost " + Fmt.exact(cost) + " each)");
			}
			else
			{
				status.setForeground(Theme.OK);
				status.setText(buy ? "Buy added; later sells of this item use " + Fmt.exact(each) + " each as cost"
					: "Sell added; no buy price known for this item, so no flip was made");
			}
		});
		body.add(left(save));
		body.add(left(status));

		f.setContentPane(Theme.scroll(body));
		f.setPreferredSize(new Dimension(420, 460));
		f.pack();
		f.setLocationByPlatform(true);
		f.setVisible(true);
	}

	/** Unix seconds for "yyyy-MM-dd HH:mm" in local time, 0 when not understood or in the future. */
	static long parseWhen(String s)
	{
		try
		{
			long ts = LocalDateTime.parse(s.trim(), WHEN).atZone(ZoneId.systemDefault()).toEpochSecond();
			return ts > System.currentTimeMillis() / 1000 + 60 ? 0 : ts;
		}
		catch (DateTimeParseException | NullPointerException e)
		{
			return 0;
		}
	}

	private static JComponent labeled(String label, JComponent field)
	{
		JPanel p = new JPanel(new GridLayout(1, 2, 6, 0));
		p.setOpaque(false);
		p.setBorder(BorderFactory.createEmptyBorder(3, 0, 0, 0));
		p.add(Cards.text(label, Theme.MUTED));
		p.add(field);
		return p;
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
