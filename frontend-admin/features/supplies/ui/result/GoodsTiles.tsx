"use client";

import { units } from "../../model/format";
import { orderSums } from "../../model/shipment";
import type { SupplyShelfCard } from "../../model/types";
import { useDesk } from "../../queries/desk";
import { Tile } from "./MoneyTiles";

/** Без права «Финансы» на месте денег — товар: сколько пришло и что из этого видят покупатели. */
export function GoodsTiles({ shelf }: { shelf: readonly SupplyShelfCard[] }) {
  const { view } = useDesk();
  const n = orderSums(view);
  const seen = shelf.filter((c) => c.active).length;
  return (
    <dl className="mt-2.5 grid grid-cols-2 gap-2 lg:grid-cols-4">
      <Tile name="Получили" value={units(n.received)} note="Зачислено на склад" />
      <Tile name="Ещё ждём" value={units(n.waiting)} />
      <Tile name="Товаров на сайте" value={String(seen)} />
      <Tile name="Покупатели не видят" value={String(shelf.length - seen)} warn={shelf.length > seen} />
    </dl>
  );
}
