"use client";

/** Что было в принятой коробке, что решили об отложенном, и как это отменить. */
import { useState } from "react";
import { QueryState } from "@/components/ui/QueryState";
import { Image } from "@/lib/image";
import { money } from "@shop/core/money";
import { formatShortDateTime } from "@shop/core/time";
import { Button } from "@shop/ui/admin-button";
import { Modal } from "@shop/ui/overlay";
import { toast } from "@shop/ui/toast";
import { units } from "../../model/format";
import { decisionText } from "../../model/issue";
import { asideKind } from "../../model/shipment";
import type { SupplyBoxHead, SupplyDecision, SupplyPosted, SupplyPutAside } from "../../model/types";
import { useTakingBack } from "../../queries/issues";
import { useBoxResult } from "../../queries/receiving";
import { ReasonSheet } from "../common/ReasonSheet";

const BOX_REASONS = ["Ошиблись в пересчёте", "Приняли не ту коробку", "Неверно указали цену"];
const DECISION_REASONS = ["Выбрали не то решение", "Поставщик ответил иначе", "Ошиблись в количестве"];

export function BoxSheet({ box, onClose }: { box: SupplyBoxHead; onClose(): void }) {
  const result = useBoxResult(box.id);
  const back = useTakingBack();
  const [asking, setAsking] = useState<"box" | SupplyDecision | null>(null);

  const takeBack = async (reason: string) => {
    if (asking === null) return;
    const done = asking === "box" ? await back.box(box.id, reason) : await back.decision(box.id, asking.id, reason);
    if (!done) return;
    setAsking(null);
    if (asking !== "box") return toast.info("Решение отменено");
    toast.info("Приход отменён. Пересчёт сохранился");
    onClose();
  };
  const posted = box.state === "POSTED";
  return (
    <>
      <Modal
        open
        onClose={onClose}
        title={`Коробка №${box.no}`}
        size="dialog"
        backClose="supply-box"
        footer={
          posted && (
            <Button variant="outline" size="lg" className="w-full" onClick={() => setAsking("box")}>
              Отменить приход
            </Button>
          )
        }
      >
        <QueryState isLoading={result.isLoading} isError={result.isError && !result.data} error={result.error} refetch={() => void result.refetch()} loadingLabel="Открываем коробку">
          {result.data && (
            <div className="flex flex-col gap-4 text-[13px] leading-snug">
              {result.data.postedAt && (
                <p className="text-[var(--text-muted)]">
                  {posted ? "Зачислена" : "Приход отменён. Была зачислена"} {[formatShortDateTime(result.data.postedAt), result.data.postedBy].filter(Boolean).join(" · ")}
                </p>
              )}
              <ul className="flex flex-col gap-2">
                {result.data.rows
                  .filter((r) => r.accepted + r.damaged > 0)
                  .map((r) => (
                    <Came key={r.goods} row={r} />
                  ))}
              </ul>
              {result.data.putAside.length > 0 && <Asides items={result.data.putAside} live={posted} onUndo={setAsking} />}
            </div>
          )}
        </QueryState>
      </Modal>
      {asking !== null && (
        <ReasonSheet
          title={asking === "box" ? "Отменить приход коробки?" : "Отменить решение?"}
          reasons={asking === "box" ? BOX_REASONS : DECISION_REASONS}
          action={asking === "box" ? "Снять со склада" : "Отменить решение"}
          busy={back.busy}
          onSay={(reason) => void takeBack(reason)}
          onClose={() => setAsking(null)}
        >
          {asking === "box"
            ? "Все товары этой коробки уйдут со склада, решения об отложенном отменятся. Пересчёт сохранится: коробку можно будет принять заново. Если что-то уже продали или отложили, отменить не получится."
            : `«${decisionText(asking)}». ${asking.action === "COUNTED" ? "Количество нужно будет назвать заново." : "Вещь снова станет отложенной, а зачисленное по этому решению уйдёт со склада."}`}
        </ReasonSheet>
      )}
    </>
  );
}

function Came({ row }: { row: SupplyPosted }) {
  const price = row.priceAfterMinor === row.priceBeforeMinor ? money(row.priceAfterMinor) : `${money(row.priceBeforeMinor)} → ${money(row.priceAfterMinor)}`;
  return (
    <li className="flex items-start gap-3 rounded-[var(--r-lg)] border border-[var(--line)] bg-[var(--surface-2)] p-2.5">
      <Image imageKey={row.picture} alt="" size={200} className="h-14 w-14 shrink-0 rounded-[var(--r-md)]" />
      <div className="min-w-0 flex-1 text-[var(--text-muted)]">
        <b className="block break-words text-[14px] text-[var(--text)]">{[row.title ?? "Товар удалён из каталога", row.variant].filter(Boolean).join(" · ")}</b>
        <span className="block">
          Зачислено {units(row.accepted)}
          {row.damaged > 0 && ` · брак ${row.damaged}`}
        </span>
        {row.accepted > 0 && <span className="block">Цена {price}</span>}
        {row.heldQty > 0 && <span className="block">Ушло в бронь {units(row.heldQty)}</span>}
      </div>
    </li>
  );
}

function Asides({ items, live, onUndo }: { items: SupplyPutAside[]; live: boolean; onUndo(d: SupplyDecision): void }) {
  return (
    <section>
      <h3 className="mb-2 font-display text-[16px] font-bold">Откладывали</h3>
      <ul className="flex flex-col gap-2">
        {items.map((x) => (
          <li key={x.id} className="rounded-[var(--r-lg)] border border-[var(--line)] bg-[var(--surface-2)] p-3">
            <b className="block break-words text-[14px]">{[x.title ?? "Товар удалён из каталога", x.variant].filter(Boolean).join(" · ")}</b>
            <span className="text-[var(--text-muted)]">
              {units(x.qty)} · {asideKind({ kind: x.kind, counted: false })}
            </span>
            {x.decisions.map((d) => (
              <Decided key={d.id} d={d} live={live && mayUndo(d, x)} onUndo={() => onUndo(d)} />
            ))}
          </li>
        ))}
      </ul>
    </section>
  );
}

/** Уточнённое количество держит остальные решения: сначала отменяют их. */
const mayUndo = (d: SupplyDecision, x: SupplyPutAside) => d.action !== "COUNTED" || x.decisions.every((o) => o.undone || o.id === d.id);

function Decided({ d, live, onUndo }: { d: SupplyDecision; live: boolean; onUndo(): void }) {
  return (
    <div className="mt-2 flex items-start justify-between gap-3 border-t border-[var(--line)] pt-2">
      <div className="min-w-0 text-[var(--text-muted)]">
        <span className={d.undone ? "line-through" : "text-[var(--text)]"}>{decisionText(d)}</span>
        {d.title && <span className="block break-words">{[d.title, d.variant].filter(Boolean).join(" · ")}</span>}
        {d.note && <span className="block break-words">«{d.note}»</span>}
        <span className="block">{[formatShortDateTime(d.at), d.by].filter(Boolean).join(" · ")}</span>
      </div>
      {d.undone ? (
        <span className="shrink-0 text-[var(--text-muted)]">Отменено</span>
      ) : (
        live && (
          <Button variant="ghost" size="sm" className="shrink-0 pointer-coarse:min-h-11" onClick={onUndo}>
            Отменить
          </Button>
        )
      )}
    </div>
  );
}
