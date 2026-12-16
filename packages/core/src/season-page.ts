/**
 * The client-side half of @shop/core/season, kept tiny on purpose: it goes into every page of both apps
 * (root layouts), so it must not pull the asset lists or the clock in. Remove with the season.
 */

export type Season = "newyear";

/** `<html data-event>` value while the season runs. */
export const SEASON_ATTR: Season = "newyear";

/** The season the page is dressed for, as the head script decided it (client only; null on the server). */
export function pageSeason(): Season | null {
  if (typeof document === "undefined") return null;
  return document.documentElement.dataset.event === SEASON_ATTR ? SEASON_ATTR : null;
}
