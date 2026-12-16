/**
 * Seasonal look (New Year 2027, the Year of the Goat): a layer over the normal site and Mini App,
 * the same trick as Halloween 2026 (tag halloween-2026-final). It turns itself on and off by date —
 * no release is needed to go back to the usual look. Remove with the event: see tools/season/README.md.
 *
 * What it switches:
 *   - `<html data-event="newyear">` (set by {@link seasonScript} in <head>, so cached ISR pages follow
 *     the clock, not the moment they were rendered) → the theme CSS of each app;
 *   - the mascot / gift-case pictures: the middlewares serve the redrawn copy under the same URL
 *     ({@link NY_SITE_ASSETS}, {@link NY_APP_ASSETS});
 *   - snow instead of sparks, the holiday slide/card on the home screens.
 *
 * Preview before / after the dates (demo stand, owner's phone): open any page with `?season=newyear`
 * (`?season=off`, `?season=auto` to undo). The head script keeps it in the `cs-season` cookie, which
 * the middlewares read too. `SEASON_FORCE` (server env, site only: `newyear` / `off`) beats both.
 */
import { nowMs } from "./time";

export { NY_SITE_ASSETS, NY_APP_ASSETS } from "./season-assets";

export type Season = "newyear";

/** 20.12.2026 00:00 Kyiv (UTC+2). */
export const NEW_YEAR_FROM = Date.parse("2026-12-19T22:00:00Z");
/** 15.01.2027 00:00 Kyiv: the whole of 14.01 (Old New Year) is still festive. */
export const NEW_YEAR_UNTIL = Date.parse("2027-01-14T22:00:00Z");

/** `<html data-event>` value while the season runs. */
export const SEASON_ATTR: Season = "newyear";

export type SeasonForce = Season | "off" | null;

/** `SEASON_FORCE` as given (anything else = follow the dates). */
export function parseSeasonForce(raw: string | undefined | null): SeasonForce {
  return raw === "newyear" || raw === "off" ? raw : null;
}

/** The season running at `now` (or forced), null outside it. */
export function activeSeason(now: number = nowMs(), force: SeasonForce = null): Season | null {
  if (force === "off") return null;
  if (force === "newyear") return "newyear";
  return now >= NEW_YEAR_FROM && now < NEW_YEAR_UNTIL ? "newyear" : null;
}

/** Cookie that holds a `?season=` preview choice. */
export const SEASON_COOKIE = "cs-season";

/** Server env force, else the preview cookie: what overrides the dates for this request. */
export function seasonOverride(env: string | undefined | null, cookie: string | undefined | null): SeasonForce {
  return parseSeasonForce(env) ?? parseSeasonForce(cookie);
}

/** Client side: the season the page shows (the attribute the head script set). */
export function pageSeason(): Season | null {
  if (typeof document === "undefined") return null;
  return document.documentElement.dataset.event === SEASON_ATTR ? SEASON_ATTR : null;
}

/**
 * Inline <head> script (ES5, like CHUNK_RECOVERY_SCRIPT): sets `data-event` by the visitor's clock
 * before the first paint. `force` comes from the server env; then `?season=` / the preview cookie.
 */
export function seasonScript(force: SeasonForce = null): string {
  return [
    "(function(){try{",
    `var C='${SEASON_COOKIE}',f=${force ? `'${force}'` : "''"};`,
    "var m=/[?&]season=(newyear|off|auto)\\b/.exec(location.search);",
    "if(m){document.cookie=C+'='+(m[1]==='auto'?';max-age=0':m[1]+';max-age=2592000')+';path=/;samesite=lax';}",
    "if(!f){var c=/(?:^|; )cs-season=(newyear|off)/.exec(document.cookie);if(m)c=m[1]==='auto'?null:[0,m[1]];f=c?c[1]:'';}",
    `var t=new Date().getTime();var on=f==='newyear'||(f!=='off'&&t>=${NEW_YEAR_FROM}&&t<${NEW_YEAR_UNTIL});`,
    `if(on)document.documentElement.setAttribute('data-event','${SEASON_ATTR}');`,
    "}catch(e){}})();",
  ].join("");
}
