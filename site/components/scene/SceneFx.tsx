"use client";

import dynamic from "next/dynamic";
import { useEffect, useState } from "react";
import { pageSeason, type Season } from "@shop/core/season-page";
import { withChunkStub } from "@shop/ui/chunk-stub";
import "./scene-fx.css";

/** The sparks canvas (the heavy part) is a separate chunk loaded after hydration; the background itself is CSS. */
const Nothing = () => null;
const Embers = dynamic(() => withChunkStub(import("./SceneEmbers").then((m) => m.Embers), Nothing), { ssr: false });
/** New Year 2027 (@shop/core/season): snow instead of the sparks, its own chunk, only while the season runs. */
const Snow = dynamic(() => withChunkStub(import("@shop/ui/season").then((m) => m.Snow), Nothing), { ssr: false });

/** Page background ("scene"): CSS gradient + the lazily loaded sparks (or snow), see SceneEmbers. */
export function SceneFx() {
  // Decided after mount: the head script has set <html data-event> by then, the server cannot know it.
  const [season, setSeason] = useState<Season | null | undefined>(undefined);
  useEffect(() => setSeason(pageSeason()), []);
  return (
    <div className="scene" data-fx={season ? "snow" : "embers"} aria-hidden>
      {season === undefined ? null : season ? <Snow className="fx-canvas" /> : <Embers />}
    </div>
  );
}
