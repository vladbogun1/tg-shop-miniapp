import { AlertTriangle } from "lucide-react";
import { Badge } from "@/components/ui/Badge";
import { cn } from "@/lib/cn";
import { money } from "@/lib/money";
import { productStock } from "@/lib/stock";
import type { AdminProduct } from "@/features/product";
import type { AdLink, AdMoney, AdRow } from "../model/types";
import { resultMinor, type Verdict } from "../model/verdict";

export function VerdictBadge({ verdict }: { verdict: Verdict }) {
  return <Badge tone={verdict.tone}>{verdict.label}</Badge>;
}

export function Figure({ label, value, tone }: { label: string; value: string; tone?: "ok" | "danger" }) {
  return (
    <div className="card-2 min-w-0 px-3 py-2">
      <div className="truncate text-[11.5px] text-[var(--text-faint)]">{label}</div>
      <div
        className={cn(
          "tabular truncate font-display text-[16px] font-bold",
          tone === "ok" ? "text-[var(--ok)]" : tone === "danger" ? "text-[var(--danger-ink)]" : "text-[var(--ink)]"
        )}
      >
        {value}
      </div>
    </div>
  );
}

/** «—»: не внесли или нельзя посчитать; ноль показываем только настоящий. */
const orDash = (v: number | null) => (v === null ? "—" : money(v));

export function MoneyFigures({ m }: { m: AdMoney }) {
  const result = resultMinor(m);
  return (
    <>
      <Figure label="Выручка" value={money(m.revenueMinor)} />
      <Figure label={m.preliminary ? "Прибыль, предв." : "Прибыль"} value={m.unknownCost > 0 ? "—" : money(m.profitMinor)} />
      <Figure label="Расход" value={orDash(m.spendMinor)} />
      <Figure label="Итог" value={orDash(result)} tone={result === null || result === 0 ? undefined : result > 0 ? "ok" : "danger"} />
    </>
  );
}

/** Переходы → оплаты в четырёх числах. */
export function FunnelFigures({ row }: { row: AdRow }) {
  return (
    <>
      <Figure label="Переходы" value={String(row.clicks)} />
      <Figure label="Вошли" value={String(row.signedIn)} />
      <Figure label="Заказы" value={String(row.orders)} />
      <Figure label="Оплачено" value={String(row.sales)} />
    </>
  );
}

/** За переходы на такой товар платят зря; null — всё в порядке. */
export function targetProblem(link: AdLink, product: AdminProduct | undefined): string | null {
  if (link.system || link.archived) return null;
  if (link.target !== "HOME" && link.target !== "SEARCH" && !link.targetTitle) return "Того, что открывает ссылка, больше нет в магазине";
  if (link.target !== "PRODUCT" || !product) return null;
  if (product.archived || product.active === false) return "Товар скрыт: люди с рекламы его не увидят";
  return productStock(product) > 0 ? null : "Товар закончился, а реклама ведёт на него";
}

export function Warning({ text }: { text: string }) {
  return (
    <p className="flex items-start gap-1.5 text-[12.5px] leading-snug text-[var(--warn)]">
      <AlertTriangle className="mt-0.5 h-3.5 w-3.5 shrink-0" aria-hidden />
      {text}
    </p>
  );
}
