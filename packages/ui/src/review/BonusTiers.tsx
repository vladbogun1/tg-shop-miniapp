"use client";

import { Camera, Check, Gift } from "lucide-react";
import type { ReactNode } from "react";
import { cn } from "../cn";

interface Tier {
  /** «С фото» */
  label: string;
  /** «−5% (до 100 ₴)» */
  value: string;
}

export interface BonusTiersTexts {
  /** «Скидка на следующий заказ» */
  title: string;
  withPhoto: Tier | null;
  withoutPhoto: Tier | null;
}

function TierBox({ tier, active, icon }: { tier: Tier; active: boolean; icon?: ReactNode }) {
  return (
    <li
      className={cn(
        "flex min-w-0 flex-1 basis-[128px] flex-col gap-0.5 rounded-[var(--r)] border px-3 py-2 transition-colors",
        active ? "border-[var(--accent)] bg-[var(--accent-soft)]" : "border-[var(--line)] bg-[var(--surface-2)]"
      )}
    >
      <span className={cn("flex items-center gap-1.5 text-[12px] font-semibold", active ? "text-[var(--ink)]" : "text-[var(--muted)]")}>
        {icon}
        {tier.label}
      </span>
      <span className={cn("font-display text-[14px] font-bold tabular-nums", active ? "text-[var(--accent-hi)]" : "text-[var(--ink)]")}>{tier.value}</span>
    </li>
  );
}

/**
 * Сколько дадут за отзыв с фото и без. Выделен всегда больший, «с фото»: иначе до выбора снимка акцент стоял бы на
 * меньшей скидке. `hasPhoto` — фото уже есть, вместо камеры галочка.
 */
export function BonusTiers({ texts, hasPhoto }: { texts: BonusTiersTexts; hasPhoto?: boolean }) {
  const Icon = hasPhoto ? Check : Camera;
  return (
    <div>
      <p className="mb-1.5 flex items-center gap-1.5 text-[12px] font-semibold text-[var(--muted)]">
        <Gift className="h-3.5 w-3.5 shrink-0 text-[var(--accent)]" strokeWidth={2.25} aria-hidden />
        {texts.title}
      </p>
      <ul className="flex flex-wrap gap-2">
        {texts.withPhoto && (
          <TierBox tier={texts.withPhoto} active icon={<Icon className="h-3.5 w-3.5 shrink-0" strokeWidth={2.25} aria-hidden />} />
        )}
        {texts.withoutPhoto && <TierBox tier={texts.withoutPhoto} active={false} />}
      </ul>
    </div>
  );
}
