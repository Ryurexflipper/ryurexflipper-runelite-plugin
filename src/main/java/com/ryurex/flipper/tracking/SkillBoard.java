package com.ryurex.flipper.tracking;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import javax.inject.Singleton;

/** Your current skill levels (real and boosted), copied from the game so the panel can check recipe requirements. */
@Singleton
public class SkillBoard
{
	/** How a recipe's level requirement stands for you. */
	public enum Fit
	{
		/** Boosted level is enough right now. */
		MET,
		/** Real level is enough, but a boost has run out or not applied. Not blocking. */
		UNKNOWN,
		/** Not enough now, but a known boost would be. */
		BOOSTABLE,
		/** Not enough. */
		SHORT
	}

	private final Map<String, int[]> levels = new ConcurrentHashMap<>();

	/** Called with the level the game shows (boosted) and your real level. */
	public void update(String skill, int real, int boosted)
	{
		levels.put(skill.toLowerCase(), new int[]{real, boosted});
	}

	public void clear()
	{
		levels.clear();
	}

	public boolean known()
	{
		return !levels.isEmpty();
	}

	/** Real level, or -1 when not logged in yet. */
	public int real(String skill)
	{
		int[] v = levels.get(skill.toLowerCase());
		return v == null ? -1 : v[0];
	}

	public int boosted(String skill)
	{
		int[] v = levels.get(skill.toLowerCase());
		return v == null ? -1 : v[1];
	}

	/** Boost a standard consumable gives for this skill (Garden pie +3 Farming); 0 when none is dependable. */
	public static int knownBoost(String skill)
	{
		return "farming".equalsIgnoreCase(skill) ? 3 : 0;
	}

	public Fit fit(String skill, int needed)
	{
		int real = real(skill);
		if (real < 0)
		{
			return Fit.UNKNOWN;
		}
		if (boosted(skill) >= needed)
		{
			return Fit.MET;
		}
		if (real + knownBoost(skill) >= needed)
		{
			return Fit.BOOSTABLE;
		}
		return Fit.SHORT;
	}

	/** One line for the recipe panel. */
	public String describe(String skill, int needed)
	{
		int real = real(skill);
		if (real < 0)
		{
			return "Needs " + skill + " " + needed + " (log in to check yours)";
		}
		int boosted = boosted(skill);
		switch (fit(skill, needed))
		{
			case MET:
				return "Needs " + skill + " " + needed + ": OK (you have " + boosted + ")";
			case BOOSTABLE:
				return "Needs " + skill + " " + needed + ": you have " + real + ", a Garden pie (+3) would do";
			default:
				return "Needs " + skill + " " + needed + ": you have " + real + ", " + (needed - boosted) + " short";
		}
	}
}
