package com.ryurex.flipper.ui;

import com.ryurex.flipper.api.ApiResult;
import com.ryurex.flipper.api.ProvenPage;
import com.ryurex.flipper.api.RyurexApiClient;
import com.ryurex.flipper.tracking.BlockList;
import com.ryurex.flipper.tracking.Watchlist;
import java.awt.BorderLayout;
import java.time.LocalDate;
import javax.swing.BorderFactory;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;

/**
 * Proven flips, in two kinds that are never mixed: real flips (made by Ryurex users and verified by the server, at least
 * 100,000 gp profit per flip after tax, users anonymous) and simulated flips (Ryurex's own paper fleets and tracker,
 * still being tested). The switch at the top picks Real, Simulated or Both.
 */
class ProvenTab implements Tab
{
	private static final DateTimeFormatter HHMM = DateTimeFormatter.ofPattern("HH:mm");

	private final RyurexApiClient api;
	private final IconCache items;
	private final BlockList blocked;
	private final JPanel root = new JPanel(new BorderLayout(0, 4));
	private final JPanel list = new JPanel();
	private final JLabel status = Cards.text(" ", Theme.MUTED);
	private boolean inFlight;
	private long loadedAtMs;
	private String source = "both";

	ProvenTab(RyurexApiClient api, IconCache items, BlockList blocked)
	{
		this.api = api;
		this.items = items;
		this.blocked = blocked;
		Theme.surface(root, Theme.BG);

		JButton refresh = Theme.button("Reload", Theme.ACCENT);
		refresh.setToolTipText("Reload the proven flips");
		refresh.addActionListener(e -> refresh(true));
		JPanel top = new JPanel(new BorderLayout(0, 3));
		Theme.surface(top, Theme.BG);
		JPanel head = new JPanel(new BorderLayout(0, 3));
		head.setOpaque(false);
		head.add(refresh, BorderLayout.NORTH);
		JPanel kinds = new JPanel(new java.awt.GridLayout(1, 3, 4, 0));
		Theme.surface(kinds, Theme.BG);
		javax.swing.ButtonGroup group = new javax.swing.ButtonGroup();
		String[][] options = {{"actual", "Real", "Real flips users made, verified by the server"},
			{"simulated", "Simulated", "Ryurex's paper fleets: still being tested"},
			{"both", "Both", "Real flips first, then simulated"}};
		for (String[] o : options)
		{
			javax.swing.JToggleButton b = new Theme.RoundToggle(o[1]);
			b.setToolTipText(o[2]);
			b.setSelected(o[0].equals(source));
			b.addActionListener(e ->
			{
				source = o[0];
				refresh(true);
			});
			group.add(b);
			kinds.add(b);
		}
		head.add(kinds, BorderLayout.SOUTH);
		top.add(head, BorderLayout.NORTH);
		JPanel texts = new JPanel();
		texts.setLayout(new BoxLayout(texts, BoxLayout.Y_AXIS));
		texts.setOpaque(false);
		status.setAlignmentX(0f);
		texts.add(status);
		top.add(texts, BorderLayout.CENTER);
		root.add(top, BorderLayout.NORTH);

		list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
		Theme.surface(list, Theme.BG);
		JScrollPane scroll = Theme.scroll(list);
		root.add(scroll, BorderLayout.CENTER);
	}

	@Override
	public String title()
	{
		return "Proven";
	}

	@Override
	public JComponent view()
	{
		return root;
	}

	@Override
	public void refresh(boolean force)
	{
		if (inFlight || (!force && System.currentTimeMillis() - loadedAtMs < 300_000))
		{
			return;
		}
		inFlight = true;
		status.setForeground(Theme.MUTED);
		status.setText(Cards.wrap("Loading proven flips..."));
		LinkedHashMap<String, String> q = new LinkedHashMap<>();
		q.put("source", source);
		api.get("api/v1/plugin/proven", q, "", ProvenPage.class, r -> Edt.run(() -> onResult(r)));
	}

	private void onResult(ApiResult<ProvenPage> r)
	{
		inFlight = false;
		if (!r.isOk())
		{
			status.setForeground(Theme.WARN);
			status.setText(Cards.wrap(r.getMessage().isEmpty() ? "Could not get proven flips" : r.getMessage()));
			return;
		}
		loadedAtMs = System.currentTimeMillis();
		ProvenPage page = r.getValue();
		list.removeAll();
		int listed = 0;
		for (ProvenPage.Item p : page.getItems())
		{
			if (!blocked.contains(p.getItemId()))
			{
				list.add(card(p));
				listed++;
			}
		}
		if (listed == 0)
		{
			list.add(emptyCard(page));
		}
		list.revalidate();
		list.repaint();
		status.setForeground(Theme.MUTED);
		status.setText(Cards.wrap((listed == 0 ? "Nothing proven yet"
			: page.getActualCount() + " real · " + page.getSimulatedCount() + " simulated · "
				+ page.getItemsTracked() + " tracked")
			+ " · " + LocalTime.now().format(HHMM)));
		status.setToolTipText(ruleTip(page));
	}

	private static String ruleTip(ProvenPage page)
	{
		return page.getRule().isEmpty() ? null : "<html>" + ConnectPanel.escape(page.getRule()) + "</html>";
	}

	/** Short card for "nothing proven yet": what has been collected and when the first result could appear. */
	private JPanel emptyCard(ProvenPage page)
	{
		double have = page.getEvidenceDays();
		double needDays = 3.0;
		String earliest = have >= needDays ? "any time now"
			: LocalDate.now().plusDays((long) Math.ceil(needDays - have)).format(DateTimeFormatter.ofPattern("d MMM"));
		JPanel card = new Theme.Round(new BorderLayout(), Theme.PANEL, true);
		card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
		card.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
		JLabel title = Cards.text("Nothing proven yet", Theme.GOLD);
		title.setFont(Theme.title());
		title.setAlignmentX(0f);
		card.add(title);
		for (String line : new String[]{
			String.format("%.1f days collected", have),
			page.getItemsTracked() + " items tracked",
			"Earliest: " + earliest})
		{
			JLabel l = Cards.text(line, Theme.TEXT);
			l.setAlignmentX(0f);
			card.add(l);
		}
		card.setToolTipText(ruleTip(page));
		card.setMaximumSize(new java.awt.Dimension(Integer.MAX_VALUE, card.getPreferredSize().height));
		return card;
	}

	private JPanel card(ProvenPage.Item p)
	{
		boolean real = "actual".equals(p.getSource());
		JLabel badge = Cards.text(real ? "REAL" : "SIMULATED", real ? Theme.OK : Theme.GOLD);
		JLabel line = Cards.text(Fmt.signedGp(p.getAvgProfitGp()) + " avg per flip", Cards.profitColor(p.getAvgProfitGp()));
		String count = real
			? p.getFlips() + (p.getFlips() == 1 ? " flip" : " flips") + " by " + p.getUsers() + (p.getUsers() == 1 ? " user" : " users")
			: p.getFlips() + " flips · " + p.getDays() + " days · " + Math.round(p.getWinRate() * 100) + "% won";
		JLabel second = Cards.text(count, Theme.MUTED);
		String prices = p.getBuyNow() > 0
			? "Now: buy " + Fmt.gp(p.getBuyNow()) + " · sell " + Fmt.gp(p.getSellNow())
			: "Avg: buy " + Fmt.gp(p.getAvgBuyGp()) + " · sell " + Fmt.gp(p.getAvgSellGp());
		JLabel third = Cards.text(prices, Theme.TEXT);
		String why = "<html><b>" + ConnectPanel.escape(p.getName()) + "</b> · " + (real ? "real flips" : "simulated")
			+ "<br>Average buy " + Fmt.gp(p.getAvgBuyGp()) + ", sell " + Fmt.gp(p.getAvgSellGp()) + ", qty " + Fmt.gp(p.getAvgQty())
			+ "<br>Average " + Fmt.signedExact(p.getAvgProfitGp()) + " per flip after tax, " + Fmt.signedExact(p.getNetGp()) + " in total"
			+ (p.getBuyNow() > 0 ? "<br>Margin now " + Fmt.signedExact(p.getMarginNow()) + " per item after tax" : "")
			+ (real
				? "<br>Made by Ryurex users and verified by the server. Users stay anonymous."
				: "<br>Ryurex's paper fleets (" + (p.getTStat() == null ? "t-stat n/a" : "t-stat " + p.getTStat()) + "). "
				+ "Still being tested: a simulation can be wrong.")
			+ "<br>Not a promise of future profit.</html>";
		return Cards.itemCard3(items, p.getItemId(), p.getName(), badge, line, second, third, why);
	}
}
