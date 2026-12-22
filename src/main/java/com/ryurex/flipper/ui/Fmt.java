package com.ryurex.flipper.ui;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.util.Locale;

/** Number, time and link formatting shared by the tabs. */
public final class Fmt
{
	/** Item links always go to the public site, never localhost (matches web /item/<name>). */
	public static final String SITE = "https://ryurexflipper.bond";

	private Fmt()
	{
	}

	/** Exact GP with thousands separators: 1,234,567. Used everywhere an amount is shown, so players always see the real number. */
	public static String gp(long v)
	{
		return exact(v);
	}

	/** Same as gp() with an explicit + for gains. */
	public static String signedGp(long v)
	{
		return signedExact(v);
	}

	/** Short GP for tight spots only (chart axes, overlay fallback): 940 / 2K / 67.4K / 674K / 1.62M / 2.1B. */
	public static String compact(long v)
	{
		long a = Math.abs(v);
		String sign = v < 0 ? "-" : "";
		if (a < 1_000)
		{
			return sign + a;
		}
		if (a < 100_000)
		{
			return sign + trim(String.format(Locale.US, "%.1f", a / 1_000.0)) + "K";
		}
		if (a < 1_000_000)
		{
			return sign + (a / 1_000) + "K";
		}
		if (a < 1_000_000_000)
		{
			return sign + trim(String.format(Locale.US, "%.2f", a / 1_000_000.0)) + "M";
		}
		return sign + trim(String.format(Locale.US, "%.2f", a / 1_000_000_000.0)) + "B";
	}

	/** Drops a trailing ".0" or ".00" so 5.0K reads 5K and 2.10B reads 2.1B. */
	private static String trim(String n)
	{
		if (n.indexOf('.') < 0)
		{
			return n;
		}
		String t = n.replaceAll("0+$", "");
		return t.endsWith(".") ? t.substring(0, t.length() - 1) : t;
	}

	/**
	 * Reads what a player types into a gold box: 1500, 1,500, 25k, 1.5m, 2b. Blank or unreadable gives null.
	 */
	public static Long parseGp(String text)
	{
		if (text == null)
		{
			return null;
		}
		String t = text.trim().toLowerCase(Locale.ROOT).replace(",", "").replace(" ", "");
		if (t.isEmpty())
		{
			return null;
		}
		double mult = 1;
		char last = t.charAt(t.length() - 1);
		if (last == 'k' || last == 'm' || last == 'b')
		{
			mult = last == 'k' ? 1_000d : last == 'm' ? 1_000_000d : 1_000_000_000d;
			t = t.substring(0, t.length() - 1);
		}
		try
		{
			double v = Double.parseDouble(t) * mult;
			if (Double.isNaN(v) || Double.isInfinite(v) || Math.abs(v) > 9e15)
			{
				return null;
			}
			return Math.round(v);
		}
		catch (NumberFormatException e)
		{
			return null;
		}
	}

	/** Full number with thousands separators, for prices you type into the Grand Exchange. */
	public static String exact(long v)
	{
		return String.format(java.util.Locale.US, "%,d", v);
	}

	/** Grand Exchange tax on one sale: 2% rounded down, none under 50 gp, at most 5M. */
	public static long geTax(long sellEach)
	{
		return sellEach < 50 ? 0 : Math.min(5_000_000L, sellEach * 2 / 100);
	}

	public static String signedExact(long v)
	{
		return (v > 0 ? "+" : "") + exact(v);
	}

	public static String signedCompact(long v)
	{
		return (v > 0 ? "+" : "") + compact(v);
	}

	public static String pct(double v)
	{
		return String.format(Locale.US, "%.1f%%", v);
	}

	public static String ago(long unixSeconds, long nowSeconds)
	{
		if (unixSeconds <= 0)
		{
			return "-";
		}
		long d = Math.max(0, nowSeconds - unixSeconds);
		if (d < 60)
		{
			return d + "s ago";
		}
		if (d < 3600)
		{
			return (d / 60) + "m ago";
		}
		if (d < 86400)
		{
			return (d / 3600) + "h ago";
		}
		return (d / 86400) + "d ago";
	}

	public static String itemUrl(String name)
	{
		String enc = URLEncoder.encode(name == null ? "" : name, StandardCharsets.UTF_8).replace("+", "%20");
		// on a Hardcore World the site should open in the Hardcore economy too
		return SITE + "/item/" + enc + (com.ryurex.flipper.api.WorldContext.isHardcore() ? "?world=hc" : "");
	}

}
