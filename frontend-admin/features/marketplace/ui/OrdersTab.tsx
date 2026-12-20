"use client";

import { Inbox } from "lucide-react";
import { useState } from "react";
import { Badge } from "@/components/ui/Badge";
import { EmptyState } from "@/components/ui/EmptyState";
import { QueryState } from "@/components/ui/QueryState";
import { SegmentedControl } from "@/components/ui/SegmentedControl";
import { money } from "@/lib/money";
import type { ShadowOrderRow } from "../api";
import { statusGroupLabel } from "../model/format";
import { useShadowOrders } from "../queries";

type Filter = "all" | "CONFLICT";

/**
 * «Заказы»: что магазин прочитал с Розетки в теневом режиме. Это журнал, а не доска: остатки не списаны,
 * в «Заказах» их нет. Конфликт — в заказе есть товар без привязки (или на паузе): после включения импорта
 * такой заказ целиком ждал бы ручного разбора.
 */
export function OrdersTab({ conflicts }: { conflicts: number }) {
  const [filter, setFilter] = useState<Filter>("all");
  const q = useShadowOrders(filter === "all" ? null : filter);
  const rows = q.data ?? [];
  return (
    <div className="flex min-w-0 flex-col gap-3">
      <SegmentedControl
        options={[
          { value: "all", label: "Все" },
          { value: "CONFLICT", label: "Конфликты", count: conflicts },
        ]}
        value={filter}
        onChange={setFilter}
      />
      <QueryState isLoading={q.isLoading} isError={q.isError} error={q.error} refetch={q.refetch}>
        {rows.length === 0 ? (
          <EmptyState icon={Inbox} title="Заказов пока нет" description="Включите режим «Тень» — новые заказы Розетки появятся здесь." />
        ) : (
          <div className="flex min-w-0 flex-col gap-2">
            {rows.map((o) => (
              <OrderCard key={o.id} order={o} />
            ))}
          </div>
        )}
      </QueryState>
    </div>
  );
}

function OrderCard({ order }: { order: ShadowOrderRow }) {
  const conflict = order.state === "CONFLICT";
  return (
    <div className="card-2 flex min-w-0 flex-col gap-1.5 p-3">
      <div className="flex flex-wrap items-center gap-2">
        <b className="tabular text-[14px] text-[var(--ink)]">Розетка №{order.externalOrderId}</b>
        <Badge tone="info">{statusGroupLabel(order.statusGroup)}</Badge>
        {conflict ? <Badge tone="danger">Конфликт</Badge> : <Badge tone="ok">Товары привязаны</Badge>}
        <span className="flex-1" />
        <span className="tabular text-[13px] font-semibold text-[var(--text)]">{money(order.totalMinor)}</span>
      </div>
      <div className="tabular text-[12px] text-[var(--text-faint)]">
        {order.createdAt?.replace("T", " ").slice(0, 16)} · статус Розетки {order.status}
      </div>
      {conflict && order.conflictReason && <p className="break-words text-[12.5px] text-[var(--danger-ink)]">{order.conflictReason}</p>}
      <ul className="flex flex-col gap-0.5 text-[12.5px] text-[var(--text-muted)]">
        {order.lines.map((l) => (
          <li key={l.purchaseId} className="flex min-w-0 gap-2">
            <span className="min-w-0 flex-1 break-words">
              {l.title} <span className="text-[var(--text-faint)]">#{l.itemId}</span>
            </span>
            <span className="tabular shrink-0">
              {l.quantity} × {money(l.priceMinor)}
            </span>
          </li>
        ))}
      </ul>
    </div>
  );
}
