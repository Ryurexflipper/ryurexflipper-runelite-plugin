package com.ryurex.flipper.api;

import java.util.List;
import lombok.Data;

/** GET /api/v1/plugin/profile: the favourites and block list of the website account. */
@Data
public class ProfilePage
{
	private List<String> favorites;
	private List<Blocked> blocklist;

	@Data
	public static class Blocked
	{
		private int id;
		private String name;
	}
}
