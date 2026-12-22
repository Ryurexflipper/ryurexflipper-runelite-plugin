package com.ryurex.flipper.ui;

import static org.junit.Assert.assertTrue;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class OfferChartDrawTest
{
	private static int painted(BufferedImage img)
	{
		int n = 0;
		for (int y = 0; y < img.getHeight(); y++)
		{
			for (int x = 0; x < img.getWidth(); x++)
			{
				if ((img.getRGB(x, y) >>> 24) != 0)
				{
					n++;
				}
			}
		}
		return n;
	}

	private static List<List<Number>> points(boolean asDouble)
	{
		List<List<Number>> pts = new ArrayList<>();
		long t = 1_800_000_000L;
		for (int i = 0; i < 60; i++)
		{
			Number ts = asDouble ? (Number) (double) (t + i * 1500L) : (Number) (t + i * 1500L);
			Number lo = asDouble ? (Number) (double) (1060 + (i % 7)) : (Number) (long) (1060 + (i % 7));
			Number hi = asDouble ? (Number) (double) (1095 + (i % 5)) : (Number) (long) (1095 + (i % 5));
			pts.add(Arrays.asList(ts, lo, hi));
		}
		return pts;
	}

	private int draw(List<List<Number>> pts, long offer)
	{
		BufferedImage img = new BufferedImage(780, 140, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = img.createGraphics();
		g.setFont(new java.awt.Font("SansSerif", java.awt.Font.PLAIN, 12));
		SlotHoverOverlay.drawChart(g, pts, offer, new Rectangle(8, 24, 764, 110), g.getFontMetrics());
		g.dispose();
		return painted(img);
	}

	@Test
	public void drawsLinesAndAxesForWholeNumberPoints()
	{
		assertTrue("nothing was painted", draw(points(false), 1067) > 2000);
	}

	@Test
	public void drawsForDecimalPointsLikeJsonProducesThem()
	{
		assertTrue("nothing was painted", draw(points(true), 1067) > 2000);
	}

	@Test
	public void aWildOfferPriceDoesNotBlankTheChart()
	{
		assertTrue(draw(points(false), 0) > 2000);
	}
}
