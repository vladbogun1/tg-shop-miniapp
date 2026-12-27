"use client";

import { shortOrderId } from "@shop/core/format";
import { formatShortDateTime } from "@shop/core/time";
import { Badge, StatusBadge } from "@/components/ui/Badge";
import { QueryState } from "@/components/ui/QueryState";
import { money } from "@/lib/money";
import type { AdPeriod } from "../model/period";
import { useAdOrders } from "../queries";

export function AdOrders({ code, period, onOpen }: { code: string; period: AdPeriod; onOpen: (id: string) => void }) {
  const q = useAdOrders(code, period);
  return (
    <QueryState isLoading={q.isLoading} isError={q.isError} error={q.error} refetch={q.refetch}>
      {(q.data ?? []).length === 0 ? (
        <p className="text-[13px] text-[var(--text-muted)]">По этой ссылке пока никто не заказал.</p>
      ) : (
        <ul className="flex min-w-0 flex-col gap-1.5">
          {(q.data ?? []).map((o) => (
            <li key={o.orderId}>
              <button type="button" onClick={() => onOpen(o.orderId)} className="card-2 focusable flex min-h-[44px] w-full flex-wrap items-center gap-x-2 gap-y-1 px-3 py-2 text-left text-[12.5px] hover:bg-[var(--surface-hover)]">
                <span className="font-mono font-semibold text-[var(--text)]">{shortOrderId(o.orderId)}</span>
                <StatusBadge status={o.status} />
                {!o.sale && o.status !== "REJECTED" && <Badge tone="warn">не оплачен</Badge>}
                <span className="tabular ml-auto font-semibold text-[var(--ink)]">{money(o.totalMinor)}</span>
                <span className="w-full text-[11.5px] text-[var(--text-faint)]">
                  Перешёл {formatShortDateTime(o.clickedAt)}, заказал {formatShortDateTime(o.orderedAt)}
                </span>
              </button>
            </li>
          ))}
        </ul>
      )}
    </QueryState>
  );
}
