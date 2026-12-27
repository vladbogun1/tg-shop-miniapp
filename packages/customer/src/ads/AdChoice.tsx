"use client";

/** Отказаться от событий TikTok или вернуть их: политика конфиденциальности сайта и кабинет Mini App. */
import { useEffect } from "react";
import type { LooseT } from "@shop/core/i18n";
import { useStoredCell } from "@shop/ui/use-stored-cell";
import { adConsentCell, type AdTracker } from "./tracker";

export function AdChoice({ ads, signedIn, t }: { ads: AdTracker; signedIn: boolean; t: LooseT }) {
  const consent = useStoredCell(adConsentCell);
  useEffect(() => {
    if (signedIn) ads.sync();
  }, [ads, signedIn]);
  const on = consent !== "0";
  return (
    <div className="flex flex-wrap items-center gap-3 rounded-[var(--r-card)] border border-[var(--line)] p-4">
      <p className="min-w-[200px] flex-1 text-[14px] text-[var(--muted)]">{t(on ? "ads.choice.on" : "ads.choice.off")}</p>
      <button
        type="button"
        onClick={() => ads.consent(!on)}
        className="min-h-[44px] rounded-[var(--r)] border border-[var(--line-strong)] px-4 font-display text-[14px] font-bold text-[var(--ink)] hover:border-[var(--ink)]"
      >
        {t(on ? "ads.consent.no" : "ads.consent.yes")}
      </button>
    </div>
  );
}
