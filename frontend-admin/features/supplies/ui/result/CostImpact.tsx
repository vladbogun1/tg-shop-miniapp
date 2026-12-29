"use client";

import { Skeleton } from "@/components/ui/Skeleton";
import { cn } from "@/lib/cn";
import { money } from "@shop/core/money";
import { errorMessage } from "@shop/core/errors";
import { Button } from "@shop/ui/admin-button";
import { units } from "../../model/format";
import type { SupplyCostPreview } from "../../model/types";
import { SumRow } from "../common/SumRow";

/** Что изменится, если записать расход. Числа посчитал сервер. */
export function CostImpact({ preview, error, stale, onRetry }: { preview: SupplyCostPreview | undefined; error: unknown; stale: boolean; onRetry(): void }) {
  if (error) {
    return (
      <div className="flex flex-wrap items-center justify-between gap-2 text-[13px]">
        <span role="alert">{errorMessage(error, undefined, "Не удалось рассчитать")}</span>
        <Button onClick={onRetry}>Повторить</Button>
      </div>
    );
  }
  if (!preview) return <Skeleton className="h-[180px] w-full" />;
  const { impact: i, rows } = preview;
  const spread = rows.reduce((n, r) => n + r.shareMinor, 0);
  const all = rows.reduce((n, r) => n + r.units, 0);
  const changed = rows.filter((r) => r.unitBeforeMinor !== r.unitAfterMinor);
  return (
    <section aria-label="Что изменится" aria-busy={stale} className={cn("panel px-3 py-2 transition-opacity", stale && "opacity-60")}>
      <dl>
        {i.units > 0 && <SumRow label="Изменится закупка у">{units(i.units)}</SumRow>}
        {preview.method === "BY_QTY" && all > 0 && spread !== 0 && <SumRow label="На единицу">{money(Math.round(spread / all))}</SumRow>}
        <SumRow label="Все затраты" strong>
          {preview.totalBeforeMinor === preview.totalAfterMinor ? money(preview.totalAfterMinor) : `${money(preview.totalBeforeMinor)} → ${money(preview.totalAfterMinor)}`}
        </SumRow>
        {preview.leftMinor !== 0 && <SumRow label="Не распределено по товарам">{money(preview.leftMinor)}</SumRow>}
        {i.sold > 0 && <Profit sold={i.sold} before={i.profitBeforeMinor} after={i.profitAfterMinor} />}
      </dl>
      {changed.length > 0 && (
        <details className="border-t border-[var(--line)] text-[13px]">
          <summary className="focusable flex min-h-11 cursor-pointer items-center">Закупка каждой штуки</summary>
          <dl className="pb-1">
            {changed.map((r) => (
              <SumRow key={`${r.lineId}-${r.goods ?? ""}`} label={[r.title ?? "Без названия", r.variant].filter(Boolean).join(" · ")}>
                {price(r.unitBeforeMinor)} → {price(r.unitAfterMinor)}
              </SumRow>
            ))}
          </dl>
        </details>
      )}
    </section>
  );
}

const price = (minor: number | null) => (minor === null ? "—" : money(minor));

/** Продажи и оплаченные деньги не меняются — меняется только то, сколько на них заработали. */
export function Profit({ sold, before, after }: { sold: number; before: number | null; after: number | null }) {
  if (before === null || after === null) return <SumRow label="Прибыль с проданных">Закупка известна не вся</SumRow>;
  return (
    <SumRow label={`Прибыль с проданных ${units(sold)}`}>
      {before === after ? money(after) : `${money(before)} → ${money(after)}`}
    </SumRow>
  );
}
