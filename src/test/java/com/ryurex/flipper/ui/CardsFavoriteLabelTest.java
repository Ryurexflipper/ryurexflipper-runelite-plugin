package com.ryurex.flipper.ui;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class CardsFavoriteLabelTest
{
	@Test
	public void labelsAddAndRemove()
	{
		assertEquals("Add Abyssal whip to favorites", Cards.favoriteLabel("Abyssal whip", false));
		assertEquals("Remove Abyssal whip from favorites", Cards.favoriteLabel("Abyssal whip", true));
	}
}
