package com.ryurex.flipper.ui;

import com.ryurex.flipper.tracking.FlipLog;
import com.ryurex.flipper.tracking.SessionLog;
import com.ryurex.flipper.tracking.TradeLog;
import java.awt.Dimension;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;

/**
 * Tracking > Every trade, "Mark as flip" under a sale that has no flip: asks what you paid for each and turns the
 * sale into a flip (tagged Manual, uploaded on the next Sync now). The cost is filled in from the stock you hold when
 * the plugin knows it.
 */
final class MarkFlipWindow
{
	private static JFrame open;

	private MarkFlipWindow()
	{
	}

	static void show(TradeLog trades, FlipLog flips, TradeLog.Trade sale)
	{
		if (open != null)
		{
			open.dispose();
		}
		JFrame f = new JFrame("Mark as flip");
		open = f;
		f.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);

		JPanel body = new JPanel();
		body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
		body.setBackground(Theme.BG);
		body.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));

		String name = flips.knowsName(sale.itemId) ? flips.name(sale.itemId) : "Item " + sale.itemId;
		body.add(left(Cards.text(name + ": sold " + Fmt.exact(sale.qty) + " at " + Fmt.exact(sale.price) + " each", Theme.GOLD)));

		long held = trades.heldCost(sale.account, sale.itemId);
		JTextField cost = new JTextField(held > 0 ? Fmt.exact(held) : "");
		JLabel status = Cards.text(held > 0 ? "Cost filled in from the stock you hold; change it if wrong" : "No buy price known: enter what you paid each", Theme.MUTED);
		JPanel row = new JPanel(new java.awt.GridLayout(1, 2, 6, 0));
		row.setOpaque(false);
		row.setBorder(BorderFactory.createEmptyBorder(6, 0, 0, 0));
		row.add(Cards.text("Paid each (gp)", Theme.MUTED));
		row.add(cost);
		body.add(left(row));

		JButton save = Theme.button("Make flip", Theme.ACCENT);
		save.addActionListener(e ->
		{
			long buyEach = RecipeCombineWindow.parseGp(cost.getText());
			if (buyEach <= 0)
			{
				status.setForeground(Theme.WARN);
				status.setText("Enter what you paid for each");
				return;
			}
			if (flips.hasFlipNear(sale.account, sale.itemId, sale.ts))
			{
				status.setForeground(Theme.WARN);
				status.setText("This sale already has a flip");
				return;
			}
			long tax = SessionLog.tax(sale.itemId, sale.price);
			long profit = (sale.price - tax - buyEach) * sale.qty;
			flips.recordManual(sale.account, sale.itemId, sale.qty, buyEach, sale.price, profit, sale.ts);
			status.setForeground(Theme.OK);
			status.setText("Flip added: " + Fmt.signedExact(profit) + " after tax");
			save.setEnabled(false);
		});
		body.add(left(save));
		body.add(left(status));

		f.setContentPane(Theme.scroll(body));
		f.setPreferredSize(new Dimension(380, 220));
		f.pack();
		f.setLocationByPlatform(true);
		f.setVisible(true);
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
