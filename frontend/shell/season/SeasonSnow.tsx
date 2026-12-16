"use client";

import dynamic from "next/dynamic";
import { useEffect, useState } from "react";
import { pageSeason } from "@shop/core/season";

/** New Year 2027 (@shop/core/season): snow canvas, its own chunk, loaded only while the season runs. */
const Snow = dynamic(() => import("@shop/ui/season").then((m) => m.Snow), { ssr: false });

/** Snow inside the Mini App's static .scene backdrop; fewer flakes than the site (phones only). */
export function SeasonSnow() {
  // Decided after mount: the head script has set <html data-event> by then.
  const [on, setOn] = useState(false);
  useEffect(() => setOn(pageSeason() !== null), []);
  return on ? <Snow max={60} className="ny-snow" /> : null;
}
