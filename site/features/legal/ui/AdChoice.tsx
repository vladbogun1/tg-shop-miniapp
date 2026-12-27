"use client";

import { useEffect } from "react";
import { adConsentCell } from "@shop/customer/ads/tracker";
import { useStoredCell } from "@shop/ui/use-stored-cell";
import { useT } from "@/i18n/context";
import { ads } from "@/lib/ads";
import { useSession } from "@/features/auth";

/** Политика конфиденциальности: отказаться от событий TikTok или вернуть их. */
export function AdChoice() {
  const t = useT();
  const consent = useStoredCell(adConsentCell);
  const { status } = useSession();
  useEffect(() => {
    if (status === "authed") ads.sync();
  }, [status]);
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
