package com.ryurex.flipper.api;

import lombok.Data;

/** Reply of POST /api/v1/plugin/flips. */
@Data
public class FlipsResult
{
	private int imported;
	private int skipped;
	/** Whether the server will count the uploaded flips for a leaderboard (null from an older server: assume yes). */
	private Leaderboard leaderboard;

	@Data
	public static class Leaderboard
	{
		private boolean eligible = true;
		private String reason = "";
	}
}
