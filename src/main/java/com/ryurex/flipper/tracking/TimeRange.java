package com.ryurex.flipper.tracking;

/** The time windows offered on the Tracking tab. Pure maths so it is easy to test. */
public final class TimeRange
{
	public static final String[] LABELS = {"Today", "7 days", "30 days", "All time"};
	private static final long[] SECONDS = {86_400L, 7 * 86_400L, 30 * 86_400L, 0};

	private TimeRange()
	{
	}

	/** Unix seconds a flip must be at or after to be shown; 0 means no limit. All time (the last entry) and unknown indexes show everything. */
	public static long since(int index, long nowSeconds)
	{
		if (index < 0 || index >= SECONDS.length || SECONDS[index] == 0)
		{
			return 0;
		}
		return nowSeconds - SECONDS[index];
	}

	public static boolean contains(int index, long ts, long nowSeconds)
	{
		long since = since(index, nowSeconds);
		return since == 0 || ts >= since;
	}
}
