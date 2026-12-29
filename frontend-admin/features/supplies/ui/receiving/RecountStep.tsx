"use client";

import { useState } from "react";
import { QueryState } from "@/components/ui/QueryState";
import { Image } from "@/lib/image";
import { toast } from "@shop/ui/toast";
import { counted, countLines, countTarget, said } from "../../model/count";
import { positions } from "../../model/format";
import type { SupplyBoxHead } from "../../model/types";
import { explain, useDesk } from "../../queries/desk";
import { useSheet } from "../../queries/receiving";
import { ActionBar } from "../common/ActionBar";
import { UnitButtons } from "./CountRow";

/** Второй пересчёт части товаров. Первое число и причину не показываем: иначе его просто повторят. */
export function RecountStep({ box, goods, onDone }: { box: SupplyBoxHead; goods: readonly string[]; onDone: () => Promise<unknown> }) {
  const desk = useDesk();
  const sheet = useSheet(box.id);
  const [going, setGoing] = useState(false);
  const lines = countLines(sheet.data?.rows ?? [], [], desk.lane.queue, box.id).filter((l) => goods.includes(l.goods));
  const rows = lines.flatMap((line) => {
    const value = counted(desk.value("COUNT", countTarget(box.id, line.goods), line.said));
    return value ? [{ line, value }] : [];
  });
  const left = rows.filter((r) => r.value.again === null).length;
  const finish = async () => {
    setGoing(true);
    try {
      await desk.flush();
      await onDone();
    } catch (e) {
      toast.error(explain(e));
      setGoing(false);
    }
  };
  return (
    <QueryState isLoading={sheet.isLoading} isError={sheet.isError && !sheet.data} error={sheet.error} refetch={() => void sheet.refetch()} loadingLabel="Открываем коробку">
      <div className="panel mb-3 p-4">
        <b className="block text-[16px]">Пересчитайте ещё раз</b>
        <p className="mt-1 text-[13px] leading-snug text-[var(--text-muted)]">Достаньте только эти товары и посчитайте их заново.</p>
      </div>
      <ul className="grid gap-2.5 xl:grid-cols-2">
        {rows.map(({ line, value }) => (
          <li key={line.goods} className="panel flex flex-col gap-3 p-3 md:p-4">
            <div className="flex items-start gap-3">
              <Image imageKey={line.picture} alt="" size={200} className="h-16 w-16 shrink-0 rounded-[var(--r-md)]" />
              <div className="min-w-0">
                <b className="block break-words text-[14px] font-semibold leading-snug md:text-[15px]">{line.title}</b>
                {line.variant && <span className="block text-[13px] text-[var(--text-muted)]">{line.variant}</span>}
              </div>
            </div>
            <UnitButtons value={value.again} label={line.title} onChange={(again) => desk.edit("COUNT", countTarget(box.id, line.goods), said({ ...value, again }), line.said)} />
          </li>
        ))}
      </ul>
      <ActionBar action="Готово" note={left > 0 ? `Осталось пересчитать: ${positions(left)}` : "Сравним с заказом"} disabled={left > 0} loading={going} onAction={() => void finish()} />
    </QueryState>
  );
}
