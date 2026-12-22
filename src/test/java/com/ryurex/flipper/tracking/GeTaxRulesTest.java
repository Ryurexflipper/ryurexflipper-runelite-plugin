package com.ryurex.flipper.tracking;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.HashMap;
import java.util.Map;
import org.junit.After;
import org.junit.Test;

public class GeTaxRulesTest
{
	@After
	public void unbind()
	{
		GeTaxRules.bindItemNames(null);
	}

	@Test
	public void rateFloorAndCap()
	{
		assertEquals(0, GeTaxRules.taxPerItem(49));
		assertEquals(1, GeTaxRules.taxPerItem(50));
		assertEquals(2, GeTaxRules.taxPerItem(149));
		assertEquals(20_000, GeTaxRules.taxPerItem(1_000_000));
		assertEquals(5_000_000, GeTaxRules.taxPerItem(2_000_000_000L));
	}

	@Test
	public void exemptItemPaysNoTax()
	{
		Map<Integer, String> names = new HashMap<>();
		names.put(13190, "Old school bond");
		names.put(4151, "Abyssal whip");
		GeTaxRules.bindItemNames(names::get);

		assertEquals(0, GeTaxRules.taxPerItem(13190, 5_000_000));
		assertEquals(20_000, GeTaxRules.taxPerItem(4151, 1_000_000));
	}

	@Test
	public void nameMatchIgnoresCaseAndSpacing()
	{
		assertTrue(GeTaxRules.isExemptName("  BRONZE ARROW "));
		assertTrue(GeTaxRules.isExemptName("Energy potion(2)"));
		assertFalse(GeTaxRules.isExemptName("Abyssal whip"));
		assertFalse(GeTaxRules.isExemptName(null));
	}

	@Test
	public void noNameBoundMeansNothingExempt()
	{
		// Before startUp binds a lookup, behaviour is the plain rule.
		assertEquals(20_000, GeTaxRules.taxPerItem(13190, 1_000_000));
	}

	@Test
	public void unknownNameIsTaxed()
	{
		GeTaxRules.bindItemNames(id -> null);
		assertEquals(20_000, GeTaxRules.taxPerItem(1, 1_000_000));
	}
}
