package com.ryurex.flipper.ui;

import org.junit.Test;
import static org.junit.Assert.*;

public class FmtTest
{
	@Test
	public void compactGp()
	{
		assertEquals("940", Fmt.compact(940));
		assertEquals("5K", Fmt.compact(5_000));
		assertEquals("2K", Fmt.compact(2_000));
		assertEquals("12K", Fmt.compact(12_000));
		assertEquals("50K", Fmt.compact(50_000));
		assertEquals("1.5K", Fmt.compact(1_500));
		assertEquals("67.4K", Fmt.compact(67_400));
		assertEquals("674K", Fmt.compact(674_190));
		assertEquals("1.62M", Fmt.compact(1_620_000));
		assertEquals("2.1B", Fmt.compact(2_100_000_000L));
		assertEquals("-8.9K", Fmt.compact(-8_921));
		assertEquals("+175K", Fmt.signedCompact(175_200));
		assertEquals("0", Fmt.signedCompact(0));
		// everyday display is the exact amount
		assertEquals("1,234,567", Fmt.gp(1_234_567));
		assertEquals("-8,921", Fmt.gp(-8_921));
		assertEquals("+175,200", Fmt.signedGp(175_200));
		assertEquals("0", Fmt.signedGp(0));
	}

	@Test
	public void itemLinksGoToPublicSiteLikeTheWeb()
	{
		assertEquals("https://ryurexflipper.bond/item/Abyssal%20whip", Fmt.itemUrl("Abyssal whip"));
		assertEquals("https://ryurexflipper.bond/item/Super%20energy%284%29", Fmt.itemUrl("Super energy(4)"));
	}

	@Test
	public void ago()
	{
		assertEquals("30s ago", Fmt.ago(970, 1000));
		assertEquals("2m ago", Fmt.ago(880, 1000));
		assertEquals("-", Fmt.ago(0, 1000));
	}

	@Test
	public void parseGpReadsPlayerShorthand()
	{
		assertEquals(Long.valueOf(1500), Fmt.parseGp("1500"));
		assertEquals(Long.valueOf(1500), Fmt.parseGp("1,500"));
		assertEquals(Long.valueOf(25_000), Fmt.parseGp("25k"));
		assertEquals(Long.valueOf(1_500_000), Fmt.parseGp(" 1.5M "));
		assertEquals(Long.valueOf(2_000_000_000L), Fmt.parseGp("2b"));
		assertEquals(Long.valueOf(-5), Fmt.parseGp("-5"));
		assertNull(Fmt.parseGp(""));
		assertNull(Fmt.parseGp(null));
		assertNull(Fmt.parseGp("abc"));
		assertNull(Fmt.parseGp("k"));
	}

	@Test
	public void geTaxRoundsDownIsZeroUnder50AndCapped()
	{
		assertEquals(0, Fmt.geTax(49));
		assertEquals(1, Fmt.geTax(50));
		assertEquals(1, Fmt.geTax(99));
		assertEquals(20_000, Fmt.geTax(1_000_000));
		assertEquals(5_000_000, Fmt.geTax(900_000_000));
	}
}
