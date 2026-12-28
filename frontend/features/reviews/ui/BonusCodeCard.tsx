"use client";

import { Check, Copy, Gift } from "lucide-react";
import { useState } from "react";
import { reviewBonusText } from "@shop/core/bonuses";
import { copyText } from "@shop/ui/copy-text";
import { toast } from "@shop/ui/toast";
import type { BonusCode } from "@/features/reviews/api";
import { useT } from "@/i18n/context";
import { formatDate } from "@/lib/format";
import { money } from "@/lib/money";
import { haptic } from "@/platform/telegram";

/** A personal promo code with a copy button, percent, valid-until and state. */
export function BonusCodeCard({ bonus }: { bonus: BonusCode }) {
  const t = useT();
  const active = bonus.state === "ACTIVE";
  return (
    <div
      className={`flex items-center gap-3 rounded-[var(--r)] border px-3 py-2.5 ${
        active
          ? "border-[color-mix(in_srgb,var(--accent)_55%,transparent)] bg-[var(--accent-soft)]"
          : "border-[var(--line)] bg-[var(--surface-2)] opacity-70"
      }`}
    >
      <Gift className="h-5 w-5 shrink-0 text-[var(--accent)]" strokeWidth={2.25} aria-hidden />
      <div className="min-w-0 flex-1">
        <p className="font-display truncate text-[15px] font-bold tracking-[0.08em] text-[var(--ink)]">
          {bonus.code}
        </p>
        <p className="text-[11px] text-[var(--muted)]">
          {[
            reviewBonusText(bonus, t, (m) => money(m)),
            bonus.expiresAt ? t("reviews.bonus.until", { date: formatDate(bonus.expiresAt) }) : null,
            t(`reviews.bonus.state.${bonus.state}`),
          ]
            .filter(Boolean)
            .join(" · ")}
        </p>
      </div>
      {active && <CopyCode value={bonus.code} />}
    </div>
  );
}

export function CopyCode({ value }: { value: string }) {
  const t = useT();
  const [copied, setCopied] = useState(false);
  return (
    <button
      type="button"
      onClick={async () => {
        haptic();
        if (await copyText(value)) {
          setCopied(true);
          window.setTimeout(() => setCopied(false), 1600);
        } else toast.error(t("common.copyFailed"));
      }}
      aria-label={copied ? t("reviews.bonus.copied") : t("reviews.bonus.copy", { code: value })}
      className="tap nb-press flex h-9 w-9 shrink-0 items-center justify-center rounded-[var(--r)] border border-[var(--line)] bg-[var(--surface-2)] text-[var(--ink)]"
    >
      {copied ? (
        <Check className="h-4 w-4 text-[var(--ok)]" strokeWidth={2.75} />
      ) : (
        <Copy className="h-4 w-4 text-[var(--muted)]" strokeWidth={2.5} />
      )}
    </button>
  );
}
