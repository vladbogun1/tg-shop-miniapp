/**
 * The one way to order names for people (categories, brands, products, facet values).
 *
 * `a.localeCompare(b)` without a locale uses the language of the machine it runs on. The server and the
 * browser then order Latin and Cyrillic names differently, and a list sorted on both sides hydrates into
 * another order than the server HTML (React #418). So the locale is always the page's own: pass it in.
 * (ESLint rule `locale-compare` forbids the one-argument form.)
 */
export function compareNames(a: string, b: string, locale: string): number {
  return a.localeCompare(b, locale);
}

/** Same, ignoring case and accents («Apple» next to «apple»): for text a visitor types or reads as a title. */
export function compareTitles(a: string, b: string, locale: string): number {
  return a.localeCompare(b, locale, { sensitivity: "base" });
}
