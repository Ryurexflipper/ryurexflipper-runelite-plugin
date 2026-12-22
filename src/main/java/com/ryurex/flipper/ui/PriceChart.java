package com.ryurex.flipper.ui;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Path2D;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Buy (low, green) and sell (high, red) price over time. The scale ignores the top and bottom 2% of prices so one
 * odd bar does not flatten the rest, gaps with no trades are bridged, and moving the mouse shows the exact prices.
 */
class PriceChart extends Theme.Round
{
	private static final DateTimeFormatter HOUR = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault());
	private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM").withZone(ZoneId.systemDefault());
	private static final DateTimeFormatter DAY_HOUR = DateTimeFormatter.ofPattern("d MMM HH:mm").withZone(ZoneId.systemDefault());

	private List<List<Number>> points = new ArrayList<>();
	private int hover = -1;
	/** Traded volume per bar as [ts, buy volume, sell volume]; empty means no volume bars. */
	private List<List<Number>> volumes = new ArrayList<>();
	/** Large chart only: dashed estimate of the next stretch with its IQR band, plus a suggested buy price line. */
	private boolean showForecast;
	private Forecast forecast;
	/** Most points drawn; longer series are averaged into this many buckets (0 = draw all). */
	private final int maxPoints;
	/** Grid lines (and price / time labels) minus one. */
	private final int steps;

	/** The small chart in the Item tab: averaged to 48 points so long ranges stay readable. */
	PriceChart()
	{
		this(48, 2, new Dimension(100, 150));
	}

	PriceChart(int maxPoints, int steps, Dimension size)
	{
		super(null, Theme.INPUT, true);
		this.maxPoints = maxPoints;
		this.steps = Math.max(1, steps);
		setPreferredSize(size);
		addMouseMotionListener(new MouseAdapter()
		{
			@Override
			public void mouseMoved(MouseEvent e)
			{
				int n = points.size();
				int w = dataWidth();
				if (n < 2 || w <= 0)
				{
					return;
				}
				int i = (int) Math.round((e.getX() - LEFT) * (n - 1) / (double) w);
				int next = Math.max(0, Math.min(n - 1, i));
				if (next != hover)
				{
					hover = next;
					repaint();
				}
			}
		});
		addMouseListener(new MouseAdapter()
		{
			@Override
			public void mouseExited(MouseEvent e)
			{
				hover = -1;
				repaint();
			}
		});
	}

	private static final int LEFT = 44;
	private static final int RIGHT = 8;
	private static final int TOP = 8;
	private static final int BOTTOM = 18;

	void setPoints(List<List<Number>> pts)
	{
		points = reduce(pts == null ? new ArrayList<>() : pts, maxPoints);
		forecast = showForecast ? Forecast.of(points) : null;
		hover = -1;
		repaint();
	}

	/** Volume bars under the lines, one per [ts, buy, sell] entry. Call before {@link #setPoints}. */
	void setVolumes(List<List<Number>> vols)
	{
		volumes = vols == null ? new ArrayList<>() : vols;
	}

	/** Turns on the estimate band and the suggested buy line (the large chart window). */
	void setShowForecast(boolean on)
	{
		showForecast = on;
	}

	/** The estimate for the current points, or null when it is off or there is too little data. */
	Forecast getForecast()
	{
		return forecast;
	}

	/** Width of the part of the plot that holds real bars; the rest on the right is for the estimate. */
	private int dataWidth()
	{
		int w = getWidth() - LEFT - RIGHT;
		return forecast != null ? (int) (w * (1 - Forecast.WIDTH)) : w;
	}

	/**
	 * A plain estimate of where prices sit next, from the latest quarter of the bars (at least 6): the median low and
	 * high with their interquartile range (25% to 75%). The suggested buy price is the median low. It summarises
	 * recent prices; it is not a promise.
	 */
	static final class Forecast
	{
		/** Share of the plot width used for the estimate on the right. */
		static final double WIDTH = 0.18;
		final long lowQ1;
		final long lowMid;
		final long lowQ3;
		final long highQ1;
		final long highMid;
		final long highQ3;

		private Forecast(long[] low, long[] high)
		{
			lowQ1 = low[0];
			lowMid = low[1];
			lowQ3 = low[2];
			highQ1 = high[0];
			highMid = high[1];
			highQ3 = high[2];
		}

		long suggestedBuy()
		{
			return lowMid;
		}

		static Forecast of(List<List<Number>> pts)
		{
			if (pts == null || pts.size() < 6)
			{
				return null;
			}
			int k = Math.max(6, pts.size() / 4);
			List<Long> lows = new ArrayList<>();
			List<Long> highs = new ArrayList<>();
			for (int i = Math.max(0, pts.size() - k); i < pts.size(); i++)
			{
				List<Number> p = pts.get(i);
				if (p == null || p.size() < 3)
				{
					continue;
				}
				if (p.get(1).longValue() > 0)
				{
					lows.add(p.get(1).longValue());
				}
				if (p.get(2).longValue() > 0)
				{
					highs.add(p.get(2).longValue());
				}
			}
			if (lows.size() < 3 || highs.size() < 3)
			{
				return null;
			}
			return new Forecast(quartiles(lows), quartiles(highs));
		}

		/** 25%, 50% and 75% points (nearest rank). */
		static long[] quartiles(List<Long> v)
		{
			List<Long> s = new ArrayList<>(v);
			s.sort(null);
			int n = s.size();
			return new long[]{s.get((n - 1) / 4), s.get((n - 1) / 2), s.get((3 * (n - 1)) / 4)};
		}
	}

	/**
	 * Averages a long series into at most {@code max} buckets: each keeps the time of its last bar and the mean of
	 * its traded buy and sell prices (0 when nothing traded in the bucket, bridged later like any gap).
	 */
	static List<List<Number>> reduce(List<List<Number>> pts, int max)
	{
		if (max <= 0 || pts.size() <= max)
		{
			return pts;
		}
		List<List<Number>> out = new ArrayList<>();
		int n = pts.size();
		for (int b = 0; b < max; b++)
		{
			int from = (int) ((long) b * n / max);
			int to = (int) ((long) (b + 1) * n / max);
			long lowSum = 0;
			long highSum = 0;
			int lows = 0;
			int highs = 0;
			long t = 0;
			for (int i = from; i < to; i++)
			{
				List<Number> p = pts.get(i);
				if (p == null || p.size() < 3)
				{
					continue;
				}
				t = p.get(0).longValue();
				long lo = p.get(1).longValue();
				long hi = p.get(2).longValue();
				if (lo > 0)
				{
					lowSum += lo;
					lows++;
				}
				if (hi > 0)
				{
					highSum += hi;
					highs++;
				}
			}
			if (t > 0)
			{
				out.add(Arrays.asList(t, lows == 0 ? 0L : Math.round(lowSum / (double) lows),
					highs == 0 ? 0L : Math.round(highSum / (double) highs)));
			}
		}
		return out;
	}

	private long at(int i, int col)
	{
		return points.get(i).get(col).longValue();
	}

	/** Value at i for a column, bridging gaps (0 = nobody traded in that bar) with the nearest known neighbours. */
	private double filled(int i, int col)
	{
		long v = at(i, col);
		if (v > 0)
		{
			return v;
		}
		int a = i - 1;
		while (a >= 0 && at(a, col) <= 0)
		{
			a--;
		}
		int b = i + 1;
		while (b < points.size() && at(b, col) <= 0)
		{
			b++;
		}
		if (a >= 0 && b < points.size())
		{
			return at(a, col) + (at(b, col) - at(a, col)) * (i - a) / (double) (b - a);
		}
		return a >= 0 ? at(a, col) : b < points.size() ? at(b, col) : 0;
	}

	@Override
	protected void paintComponent(Graphics g0)
	{
		super.paintComponent(g0);
		Graphics2D g = (Graphics2D) g0.create();
		try
		{
			g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g.setFont(Theme.body());
			int n = points.size();
			int full = getWidth() - LEFT - RIGHT;
			int w = dataWidth();
			int h = getHeight() - TOP - BOTTOM;
			if (n < 2 || w <= 0 || h <= 0)
			{
				g.setColor(Theme.MUTED);
				g.drawString("No price history", 10, getHeight() / 2);
				return;
			}
			double[] low = new double[n];
			double[] high = new double[n];
			double[] all = new double[n * 2];
			for (int i = 0; i < n; i++)
			{
				low[i] = filled(i, 1);
				high[i] = filled(i, 2);
				all[i * 2] = low[i];
				all[i * 2 + 1] = high[i];
			}
			double[] sorted = all.clone();
			if (forecast != null)
			{
				sorted = Arrays.copyOf(all, all.length + 2);
				sorted[all.length] = forecast.lowQ1;
				sorted[all.length + 1] = forecast.highQ3;
			}
			Arrays.sort(sorted);
			double lo = sorted[(int) (sorted.length * 0.02)];
			double hi = sorted[Math.min(sorted.length - 1, (int) (sorted.length * 0.98))];
			if (hi - lo < 1)
			{
				hi = lo + 1;
			}
			double pad = (hi - lo) * 0.12;
			lo = Math.max(0, lo - pad);
			hi += pad;
			double span = hi - lo;

			FontMetrics fm = g.getFontMetrics();
			// grid and price labels on the left
			for (int k = 0; k <= steps; k++)
			{
				double v = lo + span * k / (double) steps;
				int y = TOP + h - (int) (h * k / (double) steps);
				g.setColor(Theme.BORDER);
				g.drawLine(LEFT, y, LEFT + full, y);
				g.setColor(Theme.MUTED);
				String label = Fmt.compact(Math.round(v));
				g.drawString(label, LEFT - 4 - fm.stringWidth(label), y + fm.getAscent() / 2 - 1);
			}
			// time labels along the bottom
			long t0 = at(0, 0);
			long t1 = at(n - 1, 0);
			boolean multiDay = t1 - t0 > 2 * 86_400;
			DateTimeFormatter tf = multiDay ? DAY : HOUR;
			for (int k = 0; k <= steps; k++)
			{
				long t = t0 + (t1 - t0) * k / steps;
				String label = tf.format(Instant.ofEpochSecond(t));
				int x = LEFT + w * k / steps;
				int lx = k == 0 ? x : k == steps ? x - fm.stringWidth(label) : x - fm.stringWidth(label) / 2;
				g.setColor(Theme.MUTED);
				g.drawString(label, lx, getHeight() - 5);
			}

			g.setClip(LEFT, TOP, full + 1, h + 1);
			volumeBars(g, t0, t1, w, h);
			line(g, high, Theme.BAD, lo, span, w, h, n);
			line(g, low, Theme.OK, lo, span, w, h, n);
			if (forecast != null)
			{
				drawForecast(g, lo, span, w, full, h, fm);
			}
			g.setClip(null);

			if (hover >= 0 && hover < n)
			{
				int x = LEFT + (int) ((long) hover * w / (n - 1));
				g.setColor(new Color(0xf8, 0xf8, 0xf2, 90));
				g.drawLine(x, TOP, x, TOP + h);
				String l1 = "Buy " + Fmt.exact(Math.round(low[hover])) + " gp  Sell " + Fmt.exact(Math.round(high[hover])) + " gp";
				String l2 = (multiDay ? DAY_HOUR : HOUR).format(Instant.ofEpochSecond(at(hover, 0)));
				int bw = Math.max(fm.stringWidth(l1), fm.stringWidth(l2)) + 8;
				int bx = Math.min(Math.max(LEFT, x - bw / 2), getWidth() - bw - 2);
				g.setColor(new Color(0x21, 0x22, 0x2c, 235));
				g.fillRoundRect(bx, TOP + 2, bw, fm.getHeight() * 2 + 4, 8, 8);
				g.setColor(Theme.TEXT);
				g.drawString(l1, bx + 4, TOP + 2 + fm.getAscent() + 1);
				g.setColor(Theme.MUTED);
				g.drawString(l2, bx + 4, TOP + 2 + fm.getAscent() + 1 + fm.getHeight());
			}
		}
		finally
		{
			g.dispose();
		}
	}


	/** Buy (green) and sell (red) volume as stacked bars in the bottom fifth of the plot. */
	private void volumeBars(Graphics2D g, long t0, long t1, int w, int h)
	{
		if (volumes.isEmpty() || t1 <= t0)
		{
			return;
		}
		long max = 1;
		for (List<Number> v : volumes)
		{
			if (v != null && v.size() >= 3)
			{
				max = Math.max(max, v.get(1).longValue() + v.get(2).longValue());
			}
		}
		int zone = h / 5;
		int bw = Math.max(1, w / Math.max(1, volumes.size()) - 1);
		Color buy = new Color(Theme.OK.getRed(), Theme.OK.getGreen(), Theme.OK.getBlue(), 110);
		Color sell = new Color(Theme.BAD.getRed(), Theme.BAD.getGreen(), Theme.BAD.getBlue(), 110);
		int base = TOP + h;
		for (List<Number> v : volumes)
		{
			if (v == null || v.size() < 3)
			{
				continue;
			}
			long t = v.get(0).longValue();
			if (t < t0 || t > t1)
			{
				continue;
			}
			int x = LEFT + (int) ((t - t0) * w / (double) (t1 - t0)) - bw / 2;
			int hb = (int) (v.get(1).longValue() * zone / (double) max);
			int hs = (int) (v.get(2).longValue() * zone / (double) max);
			g.setColor(buy);
			g.fillRect(x, base - hb, bw, hb);
			g.setColor(sell);
			g.fillRect(x, base - hb - hs, bw, hs);
		}
	}

	/** Dashed median low and high over the estimate area with their IQR bands, and the suggested buy line. */
	private void drawForecast(Graphics2D g, double lo, double span, int w, int full, int h, FontMetrics fm)
	{
		int x0 = LEFT + w;
		int x1 = LEFT + full;
		java.util.function.DoubleToIntFunction y = v -> (int) Math.round(TOP + h - (v - lo) * h / span);
		g.setColor(new Color(0xf8, 0xf8, 0xf2, 18));
		g.fillRect(x0, TOP, x1 - x0, h);
		band(g, x0, x1, y.applyAsInt(forecast.highQ3), y.applyAsInt(forecast.highQ1), Theme.BAD);
		band(g, x0, x1, y.applyAsInt(forecast.lowQ3), y.applyAsInt(forecast.lowQ1), Theme.OK);
		g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 1f, new float[]{6f, 4f}, 0f));
		g.setColor(Theme.BAD);
		g.drawLine(x0, y.applyAsInt(forecast.highMid), x1, y.applyAsInt(forecast.highMid));
		g.setColor(Theme.OK);
		g.drawLine(x0, y.applyAsInt(forecast.lowMid), x1, y.applyAsInt(forecast.lowMid));
		int yb = y.applyAsInt(forecast.suggestedBuy());
		g.setColor(Theme.ACCENT);
		g.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 1f, new float[]{2f, 3f}, 0f));
		g.drawLine(LEFT, yb, x1, yb);
		g.setStroke(new BasicStroke(1f));
		g.drawString("Suggested buy " + Fmt.exact(forecast.suggestedBuy()) + " gp", LEFT + 4, yb - 3);
		g.setColor(Theme.MUTED);
		g.drawString("Estimate", x0 + 4, TOP + fm.getAscent() + 2);
	}

	private static void band(Graphics2D g, int x0, int x1, int yTop, int yBottom, Color c)
	{
		g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), 45));
		g.fillRect(x0, Math.min(yTop, yBottom), x1 - x0, Math.max(1, Math.abs(yBottom - yTop)));
	}

	private void line(Graphics2D g, double[] v, Color color, double lo, double span, int w, int h, int n)
	{
		Path2D.Double path = new Path2D.Double();
		for (int i = 0; i < n; i++)
		{
			double x = LEFT + (double) i * w / (n - 1);
			double y = TOP + h - (v[i] - lo) * h / span;
			if (i == 0)
			{
				path.moveTo(x, y);
			}
			else
			{
				path.lineTo(x, y);
			}
		}
		g.setColor(color);
		g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
		g.draw(path);
		g.setStroke(new BasicStroke(1f));
	}
}
