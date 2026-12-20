"use client";

import { ChevronLeft, ChevronRight, Link2, Link2Off, Pause, Play } from "lucide-react";
import { useState } from "react";
import { Button } from "@shop/ui/admin-button";
import { useConfirm } from "@shop/ui/confirm";
import { Badge } from "@/components/ui/Badge";
import { EmptyState } from "@/components/ui/EmptyState";
import { QueryState } from "@/components/ui/QueryState";
import { money } from "@/lib/money";
import type { ListingRow, RozetkaItemRow } from "../api";
import { usePauseListing, useRozetkaItems, useRozetkaListings, useUnlinkListing } from "../queries";
import { ExtraMarkupField } from "./ExtraMarkupField";
import { LinkFlow } from "./LinkFlow";

/** «Товары»: что уже привязано (наша и розеточная сторона рядом) и товары магазина на Розетке для привязки. */
export function ListingsTab({ connected }: { connected: boolean }) {
  return (
    <div className="flex min-w-0 flex-col gap-6">
      <Linked />
      {connected && <RemoteItems />}
    </div>
  );
}

function Linked() {
  const q = useRozetkaListings();
  const rows = q.data ?? [];
  return (
    <section className="flex min-w-0 flex-col gap-2">
      <span className="section-title !text-[14px] text-[var(--ink)]">Привязанные товары</span>
      <QueryState isLoading={q.isLoading} isError={q.isError} error={q.error} refetch={q.refetch}>
        {rows.length === 0 ? (
          <EmptyState icon={Link2} title="Пока ничего не привязано" description="Привяжите товары Розетки к товарам магазина ниже." />
        ) : (
          <div className="flex min-w-0 flex-col gap-2">
            {rows.map((r) => (
              <LinkedRow key={r.id} row={r} />
            ))}
          </div>
        )}
      </QueryState>
    </section>
  );
}

function LinkedRow({ row }: { row: ListingRow }) {
  const pause = usePauseListing();
  const unlink = useUnlinkListing();
  const confirm = useConfirm();
  const stockDiffers = row.externalStock != null && row.ourStock != null && row.externalStock !== row.ourStock;

  async function onUnlink() {
    const ok = await confirm({
      title: "Снять привязку?",
      message: "На Розетке товар останется как есть; заказы с ним станут конфликтными.",
      confirmLabel: "Снять",
      danger: true,
    });
    if (ok) unlink.mutate(row.id);
  }

  return (
    <div className="card-2 grid min-w-0 gap-2 p-3 md:grid-cols-[1fr_1fr_auto] md:items-center">
      <div className="min-w-0">
        <div className="line-clamp-2 break-words text-[13.5px] font-semibold text-[var(--text)]">
          {row.productTitle ?? "Товар удалён"}
          {row.variantName && <span className="text-[var(--text-muted)]"> · {row.variantName}</span>}
        </div>
        <div className="tabular text-[12px] text-[var(--text-faint)]">
          У нас: {row.ourStock ?? "—"} шт · {money(row.ourPriceMinor)} → на Розетку {money(row.suggestedPriceMinor)}
        </div>
      </div>
      <div className="min-w-0">
        <div className="line-clamp-2 break-words text-[13px] text-[var(--text-muted)]">
          Розетка #{row.externalItemId}
          {row.externalTitle && ` · ${row.externalTitle}`}
        </div>
        <div className="tabular flex flex-wrap items-center gap-2 text-[12px] text-[var(--text-faint)]">
          {row.externalSeenAt ? `${row.externalStock ?? "—"} шт · ${money(row.externalPriceMinor)}` : "ещё не видели"}
          {stockDiffers && <Badge tone="warn">Остаток расходится</Badge>}
          {!row.active && <Badge tone="neutral">Пауза</Badge>}
        </div>
      </div>
      <div className="flex flex-wrap items-center gap-1.5">
        <ExtraMarkupField row={row} />
        <Button
          variant="ghost"
          size="sm"
          icon={row.active ? <Pause className="h-4 w-4" /> : <Play className="h-4 w-4" />}
          loading={pause.isPending}
          onClick={() => pause.mutate({ id: row.id, paused: row.active })}
        >
          {row.active ? "Пауза" : "Включить"}
        </Button>
        <Button variant="ghost" size="sm" icon={<Link2Off className="h-4 w-4" />} loading={unlink.isPending} onClick={() => void onUnlink()}>
          Снять
        </Button>
      </div>
    </div>
  );
}

function RemoteItems() {
  const [page, setPage] = useState(1);
  const [open, setOpen] = useState(false);
  const [linking, setLinking] = useState<RozetkaItemRow | null>(null);
  const q = useRozetkaItems(page, open);
  const pageCount = q.data?.pageCount ?? 1;

  if (!open) {
    return (
      <div>
        <Button variant="surface" icon={<Link2 className="h-4 w-4" />} onClick={() => setOpen(true)}>
          Показать товары магазина на Розетке
        </Button>
      </div>
    );
  }
  return (
    <section className="flex min-w-0 flex-col gap-2">
      <div className="flex flex-wrap items-center gap-2">
        <span className="section-title !text-[14px] text-[var(--ink)]">Товары на Розетке</span>
        <span className="text-[12px] text-[var(--text-faint)]">
          стр. {page} из {pageCount}
        </span>
        <span className="flex-1" />
        <Button variant="ghost" size="sm" icon={<ChevronLeft className="h-4 w-4" />} disabled={page <= 1} onClick={() => setPage(page - 1)}>
          Назад
        </Button>
        <Button
          variant="ghost"
          size="sm"
          iconRight={<ChevronRight className="h-4 w-4" />}
          disabled={page >= pageCount}
          onClick={() => setPage(page + 1)}
        >
          Дальше
        </Button>
      </div>
      <QueryState isLoading={q.isLoading} isError={q.isError} error={q.error} refetch={q.refetch} loadingLabel="Спрашиваю Розетку…">
        <div className="flex min-w-0 flex-col gap-1.5">
          {(q.data?.rows ?? []).map((it) => (
            <RemoteRow key={it.id} item={it} onLink={() => setLinking(it)} />
          ))}
        </div>
      </QueryState>
      <LinkFlow item={linking} onDone={() => setLinking(null)} />
    </section>
  );
}

function RemoteRow({ item, onLink }: { item: RozetkaItemRow; onLink: () => void }) {
  return (
    <div className="card-2 flex min-w-0 items-center gap-3 p-2.5">
      <div className="min-w-0 flex-1">
        <div className="line-clamp-2 break-words text-[13px] text-[var(--text)]">{item.name}</div>
        <div className="tabular text-[12px] text-[var(--text-faint)]">
          #{item.id} · {item.stock} шт · {money(item.priceMinor)}
        </div>
      </div>
      {item.listingId != null ? (
        <Badge tone="ok">Привязан</Badge>
      ) : (
        <Button variant="surface" size="sm" icon={<Link2 className="h-4 w-4" />} onClick={onLink}>
          Привязать
        </Button>
      )}
    </div>
  );
}
