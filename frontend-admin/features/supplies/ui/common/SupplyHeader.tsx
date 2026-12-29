"use client";

import { ArrowLeft } from "lucide-react";
import Link from "next/link";
import type { ReactNode } from "react";
import { Badge } from "@/components/ui/Badge";
import { positions, units } from "../../model/format";
import type { SupplyPhase } from "../../model/types";
import { useDesk } from "../../queries/desk";
import { EditableValue } from "../ledger/EditableValue";
import { SaveIndicator } from "./SaveIndicator";

const PHASE: Record<SupplyPhase, { label: string; tone: "neutral" | "accent" | "ok" | "warn" | "info" }> = {
  READING: { label: "Читаем скрины", tone: "info" },
  REVIEW: { label: "Сверка заказа", tone: "accent" },
  FIXED: { label: "Заказано", tone: "info" },
  PARTIAL: { label: "Приехало не всё", tone: "warn" },
  RECEIVED: { label: "Получено", tone: "ok" },
  CANCELLED: { label: "Отменено", tone: "neutral" },
  MERGED: { label: "Объединено", tone: "neutral" },
};

/** Шапка поставки: что это за заказ, на каком он этапе и дошли ли правки. */
export function SupplyHeader({ actions }: { actions?: ReactNode }) {
  const { view } = useDesk();
  const seller = view.orders.map((o) => o.fields.SELLER).find(Boolean);
  // Единственную коробку отменили: приход начат, но на складе ничего нет.
  const phase = PHASE[view.phase === "PARTIAL" && view.sums.received === 0 ? "FIXED" : view.phase];
  return (
    <header className="mb-4 flex flex-col gap-2">
      <Link href="/supplies" className="focusable inline-flex min-h-9 items-center gap-1.5 self-start rounded-[var(--r-sm)] text-[13px] text-[var(--text-muted)] hover:text-[var(--text)] pointer-coarse:min-h-11">
        <ArrowLeft className="h-4 w-4" aria-hidden />
        Поставки
      </Link>
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div className="min-w-0 shrink grow basis-56">
          <h1 className="page-title text-[22px] leading-tight sm:text-[26px]">
            <EditableValue field="TITLE" target="" server={view.title} kind="text" label="Название поставки" empty={`Поставка ${view.id}`} />
          </h1>
          <div className="mt-1.5 flex flex-wrap items-center gap-x-2 gap-y-1 text-[13px] text-[var(--text-muted)]">
            <Badge tone={view.deleted ? "neutral" : phase.tone}>{view.deleted ? "Удалена" : phase.label}</Badge>
            <span>№{view.id}</span>
            {seller && seller !== view.title && <span className="min-w-0 break-words">· {seller}</span>}
            <span>
              · {positions(view.sums.lines)} · {units(view.sums.units)}
            </span>
            <SaveIndicator />
          </div>
        </div>
        {actions}
      </div>
    </header>
  );
}
