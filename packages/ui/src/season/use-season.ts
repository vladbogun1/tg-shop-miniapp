"use client";

import { useEffect, useState } from "react";
import { pageSeason, type Season } from "@shop/core/season-page";

/**
 * The season the page is dressed for (html[data-event], set by the head script of @shop/core/season),
 * or null. Always null on the server and in the first client render, so hydration matches; the
 * seasonal bits appear right after mount.
 */
export function useSeason(): Season | null {
  const [season, setSeason] = useState<Season | null>(null);
  useEffect(() => setSeason(pageSeason()), []);
  return season;
}
