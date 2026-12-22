package com.ryurex.flipper.tracking;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.function.IntFunction;

/**
 * Grand Exchange sales tax for the plugin's own profit numbers (SessionLog, RecipeBook).
 *
 * <p>Rule: 2% of the sale price per item, rounded down. Nothing under 50 gp. Capped at 5,000,000 gp per item.
 * Exempt items pay no tax. The exempt list is the same as the server's (gui/app/backend/ge_tax.py,
 * TAX_EXEMPT_NAMES). A parity test in the Python suite keeps the two in step.</p>
 *
 * <p>Exemptions are by item name, so the item ID needs a name. The plugin binds a name lookup once at startup
 * with {@link #bindItemNames}. Without one, nothing is exempt (same as before this fix).</p>
 */
public final class GeTaxRules
{
	static final long MIN_PRICE_TAXED = 50L;
	static final long MAX_TAX_PER_ITEM = 5_000_000L;

	/** Keep in step with ge_tax.py TAX_EXEMPT_NAMES. Lower case. */
	static final Set<String> EXEMPT_NAMES_LOWER = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
		"old school bond", "energy potion(1)", "energy potion(2)", "energy potion(3)", "energy potion(4)",
		"bronze arrow", "iron arrow", "steel arrow", "bronze dart", "iron dart", "steel dart", "mind rune",
		"bass", "bread", "cake", "cooked chicken", "cooked meat", "herring", "lobster", "mackerel", "meat pie", "pike",
		"salmon", "shrimps", "tuna",
		"ardougne teleport", "camelot teleport", "civitas illa fortis teleport", "falador teleport",
		"kourend castle teleport", "lumbridge teleport", "varrock teleport", "teleport to house",
		"games necklace(8)", "ring of dueling(8)",
		"chisel", "gardening trowel", "glassblowing pipe", "hammer", "needle", "pestle and mortar", "rake", "saw",
		"secateurs", "seed dibber", "shears", "spade", "watering can"
	)));

	private static volatile IntFunction<String> itemNames = id -> null;

	private GeTaxRules()
	{
	}

	/** Give the tax code a way to turn an item ID into its name. Called once from plugin startup. */
	public static void bindItemNames(IntFunction<String> lookup)
	{
		itemNames = lookup == null ? id -> null : lookup;
	}

	public static boolean isExemptName(String name)
	{
		return name != null && EXEMPT_NAMES_LOWER.contains(name.trim().toLowerCase(Locale.ROOT));
	}

	public static boolean isExempt(int itemId)
	{
		return isExemptName(itemNames.apply(itemId));
	}

	/** Tax per item at this sale price, ignoring exemptions. */
	public static long taxPerItem(long price)
	{
		if (price < MIN_PRICE_TAXED)
		{
			return 0;
		}
		return Math.min(MAX_TAX_PER_ITEM, price * 2 / 100);
	}

	/** Tax per item for this item at this sale price, with exemptions. */
	public static long taxPerItem(int itemId, long price)
	{
		return isExempt(itemId) ? 0 : taxPerItem(price);
	}
}
