"use client";

import { useEffect, useState, type ComponentType } from "react";
import { createPortal } from "react-dom";
import { pageSeason } from "@shop/core/season-page";

type SnowProps = { max?: number; className?: string };

/**
 * Snow inside the Mini App's static .scene backdrop (New Year 2027, @shop/core/season); fewer flakes
 * than the site (phones only). The snow code is its own chunk, fetched only while the season runs —
 * a plain import() rather than next/dynamic, which would add its loader to every page of the app.
 *
 * Mounted by the home screen, not the root layout: every byte in the layout lands in the First Load JS
 * of every route, and the account pages already sit at the bundle budget (scripts/bundle-baseline.txt).
 * The canvas is portalled into .scene, so it still lies behind the content.
 */
export function SeasonSnow() {
  const [Snow, setSnow] = useState<ComponentType<SnowProps> | null>(null);
  useEffect(() => {
    if (!pageSeason()) return;
    let live = true;
    import("@shop/ui/season").then((m) => live && setSnow(() => m.Snow), () => {});
    return () => {
      live = false;
    };
  }, []);
  const scene = Snow ? document.querySelector(".scene") : null;
  return Snow && scene ? createPortal(<Snow max={60} className="ny-snow" />, scene) : null;
}
