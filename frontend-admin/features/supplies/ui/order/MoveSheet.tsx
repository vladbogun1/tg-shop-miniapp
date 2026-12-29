"use client";

/** Часть заказа едет отдельно: сначала что переносим, потом куда. В черновике переезжают целые заказы. */
import { ArrowLeft, Check } from "lucide-react";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { cn } from "@/lib/cn";
import { Image } from "@/lib/image";
import { Button } from "@shop/ui/admin-button";
import { Modal } from "@shop/ui/overlay";
import { toast } from "@shop/ui/toast";
import { plural, positions, units } from "../../model/format";
import { goodsOf } from "../../model/goods";
import { fitsWith, leavesNothing, movable, movableOrders } from "../../model/order";
import type { SupplyView } from "../../model/types";
import { useDesk } from "../../queries/desk";
import { useOrderActions } from "../../queries/order";
import { Option } from "../common/Option";
import { SupplyPick } from "../common/SupplyPick";

interface Item {
  id: string;
  title: string;
  note: string;
  picture: string | null;
  lines: string[];
}

function useItems(): Item[] {
  const { view, pairs } = useDesk();
  const orders = movableOrders(view);
  if (orders.length > 0) {
    return orders.map((o, i) => ({
      id: o.id,
      title: o.fields.ORDER_NO ? `Заказ ${o.fields.ORDER_NO}` : `Заказ ${i + 1}`,
      note: [o.fields.SELLER, positions(o.positions.filter((p) => p.state === "ACTIVE").length)].filter(Boolean).join(" · "),
      picture: null,
      lines: o.positions.filter((p) => p.state === "ACTIVE").map((p) => p.id),
    }));
  }
  const free = new Set(movable(view).map((p) => p.id));
  return pairs
    .filter((p) => free.has(p.position.id))
    .map((p) => {
      const side = goodsOf(p);
      return { id: p.position.id, title: side.title, note: [side.variant, units(p.position.qty ?? 0)].filter(Boolean).join(" · "), picture: side.picture, lines: [p.position.id] };
    });
}

/** Почему столько перенести нельзя; null — можно. */
function tooMany(view: SupplyView, chosen: Item[], all: Item[]): string | null {
  const draft = view.phase === "REVIEW" || view.phase === "READING";
  if (draft) return chosen.length === all.length ? "Оставьте хотя бы один заказ. Перенести всё можно объединением поставок" : null;
  return leavesNothing(view, chosen.length) ? "Оставьте хотя бы одну строку. Перенести всё можно объединением поставок" : null;
}

export function MoveSheet({ line, onClose }: { line: string | null; onClose(): void }) {
  const { view } = useDesk();
  const router = useRouter();
  const items = useItems();
  const [ids, setIds] = useState<readonly string[]>(line === null ? [] : [line]);
  const [where, setWhere] = useState(line !== null);
  const { busy, move } = useOrderActions();
  const chosen = items.filter((i) => ids.includes(i.id));
  const refused = tooMany(view, chosen, items);
  const orders = movableOrders(view).length > 0;
  const count = orders ? `${chosen.length} ${plural(chosen.length, "заказ", "заказа", "заказов")}` : positions(chosen.length);

  const go = async (target: string | null) => {
    const there = await move(
      target,
      chosen.flatMap((i) => i.lines),
    );
    if (there === null) return;
    toast.success(target === null ? `Открыли поставку №${there}` : `Перенесли в №${there}`, { action: { label: "Открыть", onClick: () => router.push(`/supplies/${there}`) } });
    onClose();
  };

  return (
    <Modal
      open
      onClose={onClose}
      title={orders ? "Перенести заказ" : "Перенести строки"}
      size="dialog"
      backClose="supply-move"
      footer={
        where ? undefined : (
          <Button variant="accent" size="lg" className="min-h-[52px] w-full" disabled={chosen.length === 0 || refused !== null} onClick={() => setWhere(true)}>
            {chosen.length === 0 ? "Выберите, что перенести" : `Перенести ${count}`}
          </Button>
        )
      }
    >
      {!where ? (
        <div className="flex flex-col gap-2">
          <b className="text-[15px]">{orders ? "Какие заказы едут отдельно?" : "Какие строки едут отдельно?"}</b>
          {items.map((i) => (
            <Item key={i.id} item={i} on={ids.includes(i.id)} onToggle={() => setIds((now) => (now.includes(i.id) ? now.filter((x) => x !== i.id) : [...now, i.id]))} />
          ))}
          {refused && chosen.length > 0 && (
            <p role="status" className="text-[13px] text-[#F4CA83]">
              {refused}
            </p>
          )}
        </div>
      ) : (
        <div className="flex flex-col gap-4" aria-busy={busy}>
          <button type="button" disabled={busy} onClick={() => setWhere(false)} className="focusable inline-flex min-h-9 items-center gap-1.5 self-start rounded-[var(--r-sm)] text-[13px] text-[var(--text-muted)] hover:text-[var(--text)] pointer-coarse:min-h-11">
            <ArrowLeft className="h-4 w-4" aria-hidden />
            {line === null ? "Назад" : "Выбрать ещё строки"}
          </button>
          <p className="text-[14px] text-[var(--text-muted)]">Переносим {count}. До прихода это можно отменить.</p>
          <fieldset disabled={busy} className="flex flex-col gap-4 disabled:opacity-60">
            <Option title="В новую поставку" note="Получит свой номер, скрины останутся в этой" onClick={() => void go(null)} />
            <SupplyPick
              question="Или в уже открытую"
              fits={(s) => fitsWith(view, s)}
              note={(s) => `${orders ? "черновик" : "едет"}, ${units(s.sums.units)}`}
              empty="Подходящих поставок нет: нужна такая, из которой ещё ничего не пришло"
              onPick={(id) => void go(id)}
            />
          </fieldset>
        </div>
      )}
    </Modal>
  );
}

function Item({ item, on, onToggle }: { item: Item; on: boolean; onToggle(): void }) {
  return (
    <button
      type="button"
      role="checkbox"
      aria-checked={on}
      onClick={onToggle}
      className={cn("focusable flex min-h-[60px] items-center gap-3 rounded-[var(--r-lg)] border bg-[var(--surface-2)] px-3 py-2 text-left hover:bg-[var(--surface-hover)]", on ? "border-[var(--accent)]" : "border-[var(--line-strong)]")}
    >
      <span className={cn("grid h-5 w-5 shrink-0 place-items-center rounded-[var(--r-sm)] border", on ? "border-[var(--accent)] bg-[var(--accent)] text-[var(--accent-ink)]" : "border-[var(--line-strong)]")} aria-hidden>
        {on && <Check className="h-4 w-4" />}
      </span>
      {item.picture && <Image imageKey={item.picture} alt="" size={120} className="h-11 w-11 shrink-0 rounded-[var(--r-sm)]" />}
      <span className="min-w-0">
        <span className="block break-words text-[14px] font-medium leading-snug">{item.title}</span>
        <span className="text-[13px] text-[var(--text-muted)]">{item.note}</span>
      </span>
    </button>
  );
}
