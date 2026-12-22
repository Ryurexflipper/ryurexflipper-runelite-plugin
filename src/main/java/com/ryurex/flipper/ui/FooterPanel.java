package com.ryurex.flipper.ui;

import com.ryurex.flipper.RyurexFlipperConfig;
import com.ryurex.flipper.tracking.BlockList;
import com.ryurex.flipper.tracking.FlipBackfill;
import com.ryurex.flipper.tracking.OfferSync;
import java.awt.GridLayout;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;

/** The Sync now button with its result line. Shown in Settings. */
class FooterPanel extends Theme.Round
{
	private final RyurexFlipperConfig config;

	FooterPanel(OfferSync sync, RyurexFlipperConfig config, BlockList blockList, com.ryurex.flipper.tracking.Favorites favorites, FlipBackfill backfill, com.ryurex.flipper.tracking.ListSync listSync, Runnable reload)
	{
		super(new GridLayout(0, 1, 0, 2), Theme.PANEL, true);
		this.config = config;
		setBorder(BorderFactory.createEmptyBorder(5, 8, 5, 8));
		// One click: send waiting offers, merge the block list with the website account, reload what is on screen.
		// The desktop app and website read the same account from the server, so they show the result too.
		JButton syncNow = Theme.button("Sync now", Theme.ACCENT);
		syncNow.setToolTipText("Send waiting GE offers, merge your block list, watchlist and alerts with your account, and reload this tab");
		JLabel result = new JLabel(" ");
		result.setFont(Theme.body());
		result.setForeground(Theme.MUTED);
		syncNow.addActionListener(e ->
		{
			syncNow.setEnabled(false);
			result.setText("Syncing...");
			sync.poke();
			// Block list and favorites send in chunks over minutes, so they report on their own and never hold the
			// rest of the sync (or the button) back.
			java.util.concurrent.atomic.AtomicReference<String> chunkLine = new java.util.concurrent.atomic.AtomicReference<>("");
			java.util.concurrent.atomic.AtomicBoolean quickDone = new java.util.concurrent.atomic.AtomicBoolean();
			java.util.function.Consumer<String> chunkProgress = text -> Edt.run(() ->
			{
				chunkLine.set(text);
				if (quickDone.get())
				{
					result.setText(text);
				}
			});
			blockList.sync(chunkProgress, text -> chunkProgress.accept(text));
			favorites.sync(chunkProgress, text -> chunkProgress.accept(text));
			listSync.sync(lists -> backfill.run(flips -> Edt.run(() ->
			{
				reload.run();
				String line = "Synced " + java.time.LocalTime.now().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
					+ " · " + lists + " · " + flips;
				quickDone.set(true);
				result.setText(chunkLine.get().isEmpty() ? line : line + " · " + chunkLine.get());
				syncNow.setEnabled(true);
			})));
		});
		JPanel syncRow = new JPanel(new java.awt.BorderLayout(6, 0));
		syncRow.setOpaque(false);
		syncRow.add(syncNow, java.awt.BorderLayout.WEST);
		syncRow.add(result, java.awt.BorderLayout.CENTER);
		add(syncRow);
	}
}
