"use client";

/** Что стало с заказом после фиксации: что объединили, что уехало в другую поставку, чего больше не ждут. */
import Link from "next/link";
import type { ReactNode } from "react";
import { formatDayMonth } from "@shop/core/time";
import { Button } from "@shop/ui/admin-button";
import { useConfirm } from "@shop/ui/confirm";
import { units } from "../../model/format";
import { movedLines } from "../../model/order";
import type { SupplyClosed } from "../../model/types";
import { useDesk } from "../../queries/desk";
import { useOrderActions } from "../../queries/order";

export function OrderNotes() {
  const { view } = useDesk();
  const { busy, takeBack, unmerge, restore } = useOrderActions();
  const confirm = useConfirm();
  const { away, here } = movedLines(view);
  const closings = view.closings.filter((c) => !c.undone);
  const changes = view.mayEdit && !view.deleted;
  if (view.mergedInto === null && view.merged.length + away.length + here.length + closings.length === 0) return null;

  const last = view.merged[view.merged.length - 1];
  const apart = async (merged: string) => {
    const ok = await confirm({ title: `Отделить №${merged}?`, message: `Её заказы и скрины вернутся в поставку №${merged}.`, confirmLabel: "Отделить" });
    if (ok) await unmerge(merged);
  };
  const home = async (source: string, lines: string[]) => {
    const ok = await confirm({ title: `Вернуть в №${source}?`, message: "Строки снова будут в поставке, с которой их купили.", confirmLabel: "Вернуть" });
    if (ok) await takeBack(source, lines);
  };
  const again = async (c: SupplyClosed) => {
    const ok = await confirm({ title: `Снова ждать ${count(c)}?`, message: "Они вернутся в ожидаемое. Остатки не изменятся.", confirmLabel: "Снова ждать" });
    if (ok) await restore(c.id);
  };
  return (
    <ul className="panel mt-2.5 divide-y divide-[var(--line)] px-4 text-[14px] leading-snug">
      {view.mergedInto !== null && <Note>Все заказы теперь в поставке {to(view.mergedInto)}</Note>}
      {view.merged.map((id) => (
        <Note key={`m${id}`} action={changes && view.finance && id === last && canPart(view.phase) ? "Отделить" : null} busy={busy} onAction={() => void apart(id)}>
          Объединена с {to(id)}
        </Note>
      ))}
      {away.map((m) => (
        <Note key={`a${m.supply}`}>
          В {to(m.supply)} уехало: {m.text}
        </Note>
      ))}
      {here.map((m) => (
        <Note key={`h${m.supply}`}>
          Из {to(m.supply)} перенесли: {m.text}
          {changes && view.phase === "FIXED" && (
            <Button variant="ghost" className="ml-1 min-h-11" loading={busy} onClick={() => void home(m.supply, m.lines)}>
              Вернуть всё
            </Button>
          )}
        </Note>
      ))}
      {closings.map((c) => (
        <Note key={`c${c.id}`} action={changes && view.phase !== "CANCELLED" ? "Снова ждать" : null} busy={busy} onAction={() => void again(c)}>
          Не ждём {count(c)} с {formatDayMonth(c.at)}
          <span className="block text-[13px] text-[var(--text-muted)]">{[c.reason, c.lost && "деньги не вернули", c.by].filter(Boolean).join(" · ")}</span>
        </Note>
      ))}
    </ul>
  );
}

const canPart = (phase: string) => phase === "FIXED" || phase === "REVIEW" || phase === "READING";
const count = (c: SupplyClosed) => units(Object.values(c.units).reduce((n, u) => n + u, 0));

const to = (id: string) => (
  <Link href={`/supplies/${id}`} className="focusable rounded-[var(--r-sm)] underline decoration-dotted underline-offset-[5px]">
    №{id}
  </Link>
);

function Note({ children, action, busy, onAction }: { children: ReactNode; action?: string | null; busy?: boolean; onAction?(): void }) {
  return (
    <li className="flex min-h-12 items-center justify-between gap-3 py-2">
      <span className="min-w-0 break-words">{children}</span>
      {action && (
        <Button variant="ghost" className="min-h-11 shrink-0" loading={busy} onClick={onAction}>
          {action}
        </Button>
      )}
    </li>
  );
}
