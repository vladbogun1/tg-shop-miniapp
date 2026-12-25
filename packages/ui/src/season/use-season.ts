"use client";

import { pageSeason, type Season } from "@shop/core/season-page";
import { useClientValue } from "../use-client-value";

/**
 * The season the page is dressed for (html[data-event], set by the head script of @shop/core/season),
 * or null. Always null on the server and in the first client render, so hydration matches; the
 * seasonal bits appear right after mount.
 */
export function useSeason(): Season | null {
  return useClientValue(pageSeason, null);
}
