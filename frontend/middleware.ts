/**
 * New Year 2027 (@shop/core/season): the gift-case pictures are served from public/case-ny (the same
 * files, redrawn) while the season runs; outside it this passes everything through. Remove with the
 * season (tools/season/README.md).
 */
import { NextResponse, type NextRequest } from "next/server";
import { activeSeason, NY_APP_ASSETS, SEASON_COOKIE, seasonOverride } from "@shop/core/season";

export function middleware(req: NextRequest) {
  const force = seasonOverride(process.env.SEASON_FORCE, req.cookies.get(SEASON_COOKIE)?.value);
  if (!activeSeason(undefined, force) || !NY_APP_ASSETS.has(req.nextUrl.pathname)) return NextResponse.next();
  const url = req.nextUrl.clone();
  url.pathname = url.pathname.replace(/^\/case\//, "/case-ny/");
  return NextResponse.rewrite(url);
}

export const config = { matcher: ["/case/:path*"] };
