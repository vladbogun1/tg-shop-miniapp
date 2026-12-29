"use client";

import { QueryState } from "@/components/ui/QueryState";
import { cn } from "@/lib/cn";
import { money } from "@shop/core/money";
import { formatShortDateTime } from "@shop/core/time";
import { Button } from "@shop/ui/admin-button";
import { tell } from "../../model/history";
import type { SupplyEntry } from "../../model/types";
import { useSupplyHistory } from "../../queries/result";

/** Кто, когда и что изменил. */
export function HistoryPanel() {
  const history = useSupplyHistory();
  const entries = history.data?.pages.flatMap((p) => p.items) ?? [];
  return (
    <QueryState isLoading={history.isLoading} isError={history.isError && !history.data} error={history.error} refetch={() => void history.refetch()} loadingLabel="Открываем историю">
      <ol className="panel divide-y divide-[var(--line)] px-4">
        {entries.map((e) => (
          <Entry key={e.id} entry={e} />
        ))}
      </ol>
      {history.hasNextPage && (
        <Button variant="surface" className="mt-3 min-h-11 w-full" loading={history.isFetchingNextPage} onClick={() => void history.fetchNextPage()}>
          Показать раньше
        </Button>
      )}
    </QueryState>
  );
}

function Entry({ entry }: { entry: SupplyEntry }) {
  const { title, lines, profit } = tell(entry);
  const change = profit ? profit.after - profit.before : 0;
  return (
    <li className="py-3 text-[13px] leading-snug">
      <span className="text-[12px] text-[var(--text-muted)]">
        {formatShortDateTime(entry.at)} · {entry.by || "Автоматически"}
      </span>
      <b className="block text-[14px] font-semibold">{title}</b>
      {lines.map((l) => (
        <span key={l} className="block break-words text-[var(--text-muted)]">
          {l}
        </span>
      ))}
      {profit && (
        <span className="tabular mt-1 block">
          Прибыль {money(profit.before)} → {money(profit.after)}{" "}
          <span className={cn(change < 0 ? "text-[#F6B84B]" : "text-[#54D98A]")}>
            ({change > 0 ? "+" : ""}
            {money(change)})
          </span>
        </span>
      )}
    </li>
  );
}
