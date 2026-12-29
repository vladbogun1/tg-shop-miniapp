"use client";

import { ReceiptText } from "lucide-react";
import Link from "next/link";
import { EmptyState } from "@/components/ui/EmptyState";
import { QueryState } from "@/components/ui/QueryState";
import { money } from "@shop/core/money";
import { formatDayMonth } from "@shop/core/time";
import { units } from "../../model/format";
import type { SupplySale, SupplySalesView } from "../../model/types";
import { useSales } from "../../queries/result";
import { SumRow } from "../common/SumRow";

/** Вкладка «Продажи»: что из этой поставки уже купили и сколько на этом заработали. */
export function SalesPanel() {
  const sales = useSales();
  const s = sales.data;
  return (
    <QueryState isLoading={sales.isLoading} isError={sales.isError && !s} error={sales.error} refetch={() => void sales.refetch()} loadingLabel="Считаем продажи">
      {s &&
        (s.sales.length === 0 && s.reserved === 0 ? (
          <EmptyState icon={ReceiptText} title="Продаж из этой поставки пока нет" description="Здесь появятся выручка и прибыль по проданным товарам." />
        ) : (
          <div className="grid items-start gap-3 lg:grid-cols-[360px_1fr]">
            <Sum sales={s} />
            {s.sales.length === 0 ? (
              <EmptyState icon={ReceiptText} title="Ждём оплату" description="Товар из этой поставки уже заказали. Выручка и прибыль появятся после оплаты." />
            ) : (
              <ul className="flex flex-col gap-2">
                {s.sales.map((x) => (
                  <Sale key={`${x.orderId}-${x.lineId ?? ""}-${x.title}-${x.unitMinor ?? ""}`} sale={x} />
                ))}
              </ul>
            )}
          </div>
        ))}
    </QueryState>
  );
}

function Sum({ sales: s }: { sales: SupplySalesView }) {
  return (
    <section className="panel p-4">
      <h2 className="mb-1 text-[15px] font-semibold">Итог продаж</h2>
      <dl>
        <SumRow label="Получено">{units(s.arrived)}</SumRow>
        <SumRow label="Продано">{units(s.sold)}</SumRow>
        {s.reserved > 0 && <SumRow label="В заказах, ещё не оплачены">{units(s.reserved)}</SumRow>}
        <SumRow label="Осталось из поставки">{units(s.left)}</SumRow>
        <SumRow label="Выручка">{money(s.revenueMinor)}</SumRow>
        <SumRow label="Себестоимость проданного">{money(s.costMinor)}</SumRow>
        <SumRow label={s.preliminary ? "Предварительная прибыль" : "Прибыль"} strong>
          {s.profitMinor === null ? "Закупка известна не вся" : money(s.profitMinor)}
        </SumRow>
        <SumRow label="Стоимость оставшихся товаров">{money(s.leftMinor)}</SumRow>
      </dl>
      {s.preliminary && <p className="mt-1 text-[13px] leading-snug text-[var(--text-muted)]">Когда внесёте оставшиеся расходы, прибыль пересчитается сама.</p>}
    </section>
  );
}

function Sale({ sale: x }: { sale: SupplySale }) {
  return (
    <li>
      <Link href={`/orders/${x.orderId}`} className="focusable panel flex items-start justify-between gap-3 px-4 py-3 text-[13px] leading-snug hover:bg-[var(--surface-hover)]">
        <span className="min-w-0">
          <b className="block break-words text-[14px] font-semibold">{x.title}</b>
          <span className="text-[var(--text-muted)]">{[x.variant, units(x.units), formatDayMonth(x.at)].filter(Boolean).join(" · ")}</span>
        </span>
        <span className="tabular shrink-0 text-right">
          <b className="block text-[14px]">{money(x.revenueMinor)}</b>
          <span className="text-[var(--text-muted)]">{x.profitMinor === null ? "Закупка неизвестна" : `Прибыль ${money(x.profitMinor)}`}</span>
        </span>
      </Link>
    </li>
  );
}
