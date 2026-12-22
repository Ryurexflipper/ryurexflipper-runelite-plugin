package com.ryurex.flipper.ui;

import com.ryurex.flipper.api.RefreshStatus;
import com.ryurex.flipper.api.RyurexApiClient;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import javax.swing.JLabel;
import javax.swing.SwingConstants;
import javax.swing.Timer;

/** "Prices updated 23:41:05 · next 0:37". Ticks each second on a Swing timer, re-synced from the server every minute. */
class PriceRefreshLabel extends JLabel
{
	private static final int RESYNC_SECONDS = 60;
	private static final int STALE_AFTER_SECONDS = 180;
	private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault());

	private final RyurexApiClient api;
	private final Timer ticker = new Timer(1000, e -> tick());
	private volatile Long lastTs;
	private volatile int intervalSec = 60;
	private int sinceSync;

	PriceRefreshLabel(RyurexApiClient api)
	{
		super(" ", SwingConstants.CENTER);
		this.api = api;
		setFont(Theme.body());
		setForeground(Theme.MUTED);
		setToolTipText("Prices refresh every minute");
	}

	void start()
	{
		sinceSync = 0;
		sync();
		if (!ticker.isRunning())
		{
			ticker.start();
		}
	}

	void stop()
	{
		ticker.stop();
	}

	private void sync()
	{
		api.get("/api/v1/plugin/refresh-status", RefreshStatus.class, result ->
		{
			if (result.isOk() && result.getValue() != null && result.getValue().getLastTs() != null)
			{
				lastTs = result.getValue().getLastTs();
				intervalSec = Math.max(1, result.getValue().getIntervalSec());
				Edt.run(this::tick);
			}
		});
	}

	private void tick()
	{
		if (++sinceSync >= RESYNC_SECONDS)
		{
			sinceSync = 0;
			sync();
		}
		Long last = lastTs;
		if (last == null)
		{
			setText(" ");
			return;
		}
		long now = System.currentTimeMillis() / 1000;
		String clock = CLOCK.format(Instant.ofEpochSecond(last));
		if (now - last > STALE_AFTER_SECONDS)
		{
			setForeground(Theme.BAD);
			setText("Prices stale · updated " + clock);
			return;
		}
		setForeground(Theme.MUTED);
		long left = last + intervalSec - now;
		setText("Prices updated " + clock + " · next " + (left > 0 ? left / 60 + ":" + String.format("%02d", left % 60) : "now"));
	}
}
