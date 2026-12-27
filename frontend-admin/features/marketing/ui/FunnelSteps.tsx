import { ratio } from "../model/funnel";
import type { AdRow } from "../model/types";

const STEPS: { key: keyof Omit<AdRow, "code">; label: string }[] = [
  { key: "clicks", label: "Перешли" },
  { key: "checkouts", label: "Начали оформлять" },
  { key: "signedIn", label: "Вошли через Telegram" },
  { key: "orders", label: "Оформили заказ" },
  { key: "sales", label: "Купили" },
];

/** Шаги от перехода до покупки: число и доля от всех переходов. Заказы — штуки, поэтому у постоянного покупателя их больше одного. В Mini App входить не нужно: Telegram уже знает, кто это. */
export function FunnelSteps({ row, miniApp }: { row: AdRow; miniApp: boolean }) {
  return (
    <ol className="flex min-w-0 flex-col gap-2.5">
      {STEPS.filter((s) => !(miniApp && s.key === "signedIn")).map(({ key, label }) => {
        const share = ratio(row[key], row.clicks);
        return (
          <li key={key} className="min-w-0">
            <div className="flex items-baseline justify-between gap-3 text-[13px]">
              <span className="min-w-0 text-[var(--text-muted)]">{label}</span>
              <span className="tabular shrink-0 font-display font-bold text-[var(--ink)]">
                {row[key]}
                {key !== "clicks" && <span className="ml-2 font-normal text-[var(--text-faint)]">{share.label}</span>}
              </span>
            </div>
            <div className="mt-1 h-1.5 overflow-hidden rounded-full bg-[var(--surface-3)]" aria-hidden>
              <div className="h-full rounded-full bg-[var(--accent)]" style={{ width: `${share.width}%` }} />
            </div>
          </li>
        );
      })}
    </ol>
  );
}
