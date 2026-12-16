/**
 * New Year 2027 (@shop/core/season): the gift-case pictures are served from public/case-ny (the same
 * files, redrawn) while the season runs; outside it this passes everything through. Remove with the
 * season (tools/season/README.md).
 *
 * The Mini App's HTML is prerendered at build time, so its head script cannot see the runtime
 * SEASON_FORCE (demo stand). Pages therefore carry it as the cs-season cookie, which the head script
 * reads; without SEASON_FORCE (prod) pages pass through untouched.
 */
import { NextResponse, type NextRequest } from "next/server";
import { activeSeason, NY_APP_ASSETS, parseSeasonForce, SEASON_COOKIE, seasonOverride } from "@shop/core/season";

export function middleware(req: NextRequest) {
  const { pathname } = req.nextUrl;
  if (!pathname.startsWith("/case/")) return pageCookie(req);
  const force = seasonOverride(process.env.SEASON_FORCE, req.cookies.get(SEASON_COOKIE)?.value);
  if (!activeSeason(undefined, force) || !NY_APP_ASSETS.has(pathname)) return NextResponse.next();
  const url = req.nextUrl.clone();
  url.pathname = pathname.replace(/^\/case\//, "/case-ny/");
  return NextResponse.rewrite(url);
}

/** SEASON_FORCE → cs-season cookie for one day (it lapses by itself once the variable is gone). */
function pageCookie(req: NextRequest) {
  const force = parseSeasonForce(process.env.SEASON_FORCE);
  const res = NextResponse.next();
  if (force && req.cookies.get(SEASON_COOKIE)?.value !== force) {
    // sameSite "none": Telegram Desktop/Web open the app in a cross-site iframe
    res.cookies.set(SEASON_COOKIE, force, { path: "/", maxAge: 86400, sameSite: "none", secure: true });
  }
  return res;
}

export const config = {
  // gift-case pictures + pages (not Next's own files and not other static files)
  matcher: ["/case/:path*", "/((?!_next/|case/|.*\\.[a-zA-Z0-9]+$).*)"],
};
