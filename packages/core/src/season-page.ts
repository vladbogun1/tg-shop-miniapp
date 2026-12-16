/**
 * The client-side half of @shop/core/season, kept tiny on purpose: it goes into every page of both apps
 * (root layouts), so it must not pull the asset lists or the clock in. Remove with the season.
 */

export type Season = "newyear";

/** `<html data-event>` value while the season runs. */
export const SEASON_ATTR: Season = "newyear";

/** `window` property where the head script also keeps its decision (see {@link pageSeason}). */
export const SEASON_GLOBAL = "__csSeason";

/**
 * The season the page is dressed for, as the head script decided it (client only; null on the server).
 * A hydration error makes React render the whole page again on the client, and that wipes every
 * <html> attribute it did not render itself — so the attribute is put back from the window copy here
 * (every app calls this right after mount).
 */
export function pageSeason(): Season | null {
  if (typeof document === "undefined") return null;
  const html = document.documentElement;
  const decided = (window as unknown as Record<string, unknown>)[SEASON_GLOBAL];
  if (decided === SEASON_ATTR && html.dataset.event !== SEASON_ATTR) html.dataset.event = SEASON_ATTR;
  return html.dataset.event === SEASON_ATTR ? SEASON_ATTR : null;
}
