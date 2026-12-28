"use client";

/** Один ФОП: шкала лимита, три суммы, касса и действия. */
import { useState } from "react";
import { ArrowRightLeft, SlidersHorizontal, TriangleAlert } from "lucide-react";
import { Button } from "@shop/ui/admin-button";
import { Badge } from "@/components/ui/Badge";
import { money } from "@/lib/money";
import { cn } from "@/lib/cn";
import { leftText, limitBar, ordersText, sharePercent, type LimitBar } from "../model/sellers";
import type { Cashier, SellerView } from "../model/types";
import { CashierRow } from "./CashierRow";
import { MoveOrdersModal } from "./MoveOrdersModal";
import { PlanModal } from "./PlanModal";

const BAR_COLOR: Record<LimitBar["state"], string> = { ok: "var(--accent)", near: "var(--warn)", over: "var(--danger)" };
const LEFT_COLOR: Record<LimitBar["state"], string> = { ok: "text-[var(--ink)]", near: "text-[var(--warn)]", over: "text-[var(--danger-ink)]" };

function Limit({ s }: { s: SellerView }) {
  const bar = limitBar(s);
  if (!bar) return <p className="text-[13px] text-[var(--text-muted)]">Лимит года не задан: магазин считает оборот, но не предупредит о превышении.</p>;
  const color = BAR_COLOR[bar.state];
  const used = Math.round(bar.gotPct + bar.expectedPct);
  return (
    <div className="flex flex-col gap-1.5">
      <div className="flex flex-wrap items-baseline justify-between gap-x-3">
        <span className={cn("tabular text-[16px] font-semibold", LEFT_COLOR[bar.state])}>{leftText(s.leftMinor ?? 0)}</span>
        <span className="tabular text-[12.5px] text-[var(--text-muted)]">из {money(s.limitMinor)}</span>
      </div>
      <div role="progressbar" aria-valuemin={0} aria-valuemax={100} aria-valuenow={used} aria-label={`Лимит «${s.name}»: занято ${used}%`} className="flex h-2 overflow-hidden rounded-full bg-[var(--surface-3)]">
        <div className="h-full" style={{ width: `${bar.gotPct}%`, background: color }} />
        <div className="h-full opacity-45" style={{ width: `${bar.expectedPct}%`, background: color }} />
      </div>
    </div>
  );
}

function Sum({ label, minor }: { label: string; minor: number }) {
  return (
    <div className="flex min-w-0 items-baseline justify-between gap-3 sm:flex-col sm:items-start sm:gap-0.5">
      <dt className="text-[12.5px] text-[var(--text-muted)]">{label}</dt>
      <dd className="tabular whitespace-nowrap text-[14px] font-semibold text-[var(--text)]">{money(minor)}</dd>
    </div>
  );
}

interface Props {
  seller: SellerView;
  all: SellerView[];
  /** Заказы делятся по обороту: тогда видна доля. */
  split: boolean;
  cashiers: Cashier[];
}

export function SellerCard({ seller: s, all, split, cashiers }: Props) {
  const [modal, setModal] = useState<"plan" | "move" | null>(null);
  const cashier = cashiers.find((c) => c.sellerId === s.id);
  const close = () => setModal(null);
  return (
    <li className={cn("card-2 flex min-w-0 flex-col gap-3.5 rounded-[var(--r-md)] p-3.5", s.main && "!border-[var(--accent)]")}>
      <div className="flex min-w-0 flex-wrap items-center gap-2">
        <h3 className="min-w-0 break-words text-[15px] font-semibold text-[var(--ink)]">{s.name}</h3>
        {s.main && <Badge tone="accent">основной</Badge>}
        {split && <Badge>{sharePercent(s, all)}% новых заказов</Badge>}
      </div>
      <Limit s={s} />
      <dl className="grid min-w-0 gap-x-4 gap-y-1.5 sm:grid-cols-3">
        <Sum label="Получено в магазине" minor={s.receivedMinor} />
        <Sum label="Ещё ждём по заказам" minor={s.expectedMinor} />
        <Sum label="Доход вне магазина" minor={s.otherIncomeMinor} />
      </dl>
      {s.notReady && (
        <p className="flex items-start gap-2 text-[13px] text-[var(--warn)]">
          <TriangleAlert className="mt-0.5 h-4 w-4 shrink-0" />
          <span className="min-w-0">Не готов к новым заказам: {s.notReady}</span>
        </p>
      )}
      {cashier && <CashierRow cashier={cashier} first={cashiers.find((c) => c.first)} />}
      <div className="flex flex-wrap gap-2">
        <Button size="sm" variant="surface" className="max-sm:w-full" icon={<SlidersHorizontal className="h-4 w-4" />} onClick={() => setModal("plan")}>
          Лимит и доля
        </Button>
        {all.length > 1 && s.toShip > 0 && (
          <Button size="sm" variant="ghost" className="max-sm:w-full" icon={<ArrowRightLeft className="h-4 w-4" />} onClick={() => setModal("move")}>
            Передать {ordersText(s.toShip)}
          </Button>
        )}
      </div>
      {modal === "plan" && <PlanModal seller={s} onClose={close} />}
      {modal === "move" && <MoveOrdersModal from={s} all={all} onClose={close} />}
    </li>
  );
}
