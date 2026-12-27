"use client";

/** «Состав и сумма»: позиции, приз кейса, итоги и кнопки правки заказа (доплата — в «Требует внимания»). */
import { useState } from "react";
import type { AdminOrderDetail } from "../../api";
import { hasItemHistory, initialTotal } from "../../model/item-history";
import type { DetailHandlers } from "./types";
import { CaseGiftNotes } from "./CaseGiftNotes";
import { GoneItems, ItemBranches } from "./ItemHistory";
import { ItemsActions } from "./ItemsActions";
import { OrderItemRow } from "./OrderItemRow";
import { Section } from "./section";
import { TotalsBlock } from "./TotalsBlock";

export function ItemsSection({ order, h }: { order: AdminOrderDetail; h: DetailHandlers }) {
  const [showHistory, setShowHistory] = useState(true);
  return (
    <Section
      title="Состав и сумма"
      action={
        hasItemHistory(order) && (
          <button
            type="button"
            aria-expanded={showHistory}
            onClick={() => setShowHistory((v) => !v)}
            className="hit text-[12.5px] font-semibold text-[var(--accent-hi)] hover:underline"
          >
            {showHistory ? "Скрыть изменения" : "Показать изменения"}
          </button>
        )
      }
    >
      <div className="flex flex-col gap-3">
        {order.items.map((it, i) => (
          <div key={it.id ?? i}>
            <OrderItemRow it={it} order={order} h={h} />
            {showHistory && <ItemBranches it={it} order={order} h={h} />}
          </div>
        ))}
        <CaseGiftNotes order={order} h={h} />
      </div>
      {showHistory && <GoneItems order={order} />}
      <TotalsBlock order={order} was={showHistory ? initialTotal(order) : null} />
      <ItemsActions order={order} h={h} />
    </Section>
  );
}
