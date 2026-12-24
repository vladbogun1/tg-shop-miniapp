import type { CatalogBrand } from "@shop/core/catalog";
import { compareNames } from "@shop/core/collate";
import type { Locale } from "@shop/core/i18n";

/**
 * Brands of the home-page strip: those with products, biggest first, equal counts by name.
 *
 * Called on the server only (the home page), and the strip draws the list as given. Names mix Latin and
 * Cyrillic, and which script goes first depends on the collation: sorted again in the browser, the same
 * brands came out in another order than in the server HTML, which is React #418.
 */
export function brandStrip(brands: CatalogBrand[], locale: Locale): CatalogBrand[] {
  return brands
    .filter((b) => b.productCount > 0)
    .sort((a, b) => b.productCount - a.productCount || compareNames(a.name, b.name, locale));
}
