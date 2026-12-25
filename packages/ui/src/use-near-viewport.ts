"use client";

import { useCallback, useEffect, useState } from "react";
import { useHydrated } from "./use-hydrated";

/**
 * How far ahead of the viewport a photo starts downloading. Native `loading="lazy"` in Chromium
 * starts 1250–2500px ahead, so a catalog opened on a phone pulled ~20 off-screen photos alongside
 * the 4 visible ones and the visible ones arrived last.
 */
const NEAR_MARGIN = "300px 200px";

/**
 * True once the element is within NEAR_MARGIN of the viewport (or right away when `eager`).
 * `near` is derived (`eager || seen`), not copied into state by an effect; the observer only reports
 * from its callback. Without IntersectionObserver the element counts as near, but only after
 * hydration, so the server HTML and the first client render still agree (no #418).
 */
export function useNearViewport(eager: boolean): readonly [boolean, (el: HTMLElement | null) => void] {
  const [seen, setSeen] = useState(false);
  const [el, setEl] = useState<HTMLElement | null>(null);
  const hydrated = useHydrated();
  const noObserver = hydrated && typeof IntersectionObserver === "undefined";
  // Уже показанное eager-изображение остаётся показанным, если eager потом погас.
  if (eager && !seen) setSeen(true);
  const near = seen || noObserver;
  useEffect(() => {
    if (near || !el) return;
    const io = new IntersectionObserver(
      (entries) => {
        if (entries.some((e) => e.isIntersecting)) {
          setSeen(true);
          io.disconnect();
        }
      },
      { rootMargin: NEAR_MARGIN }
    );
    io.observe(el);
    return () => io.disconnect();
  }, [near, el]);
  const attach = useCallback((node: HTMLElement | null) => setEl(node), []);
  return [near, attach] as const;
}
