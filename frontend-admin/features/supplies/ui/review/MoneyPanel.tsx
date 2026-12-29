"use client";

import { useQuery } from "@tanstack/react-query";
import { Lock } from "lucide-react";
import type { ReactNode } from "react";
import { EmptyState } from "@/components/ui/EmptyState";
import { Select } from "@/components/ui/Select";
import { cn } from "@/lib/cn";
import { money } from "@shop/core/money";
import { QUERY_PRESETS } from "@shop/core/query";
import { Button } from "@shop/ui/admin-button";
import { suppliesApi } from "../../api";
import { supplyKeys } from "../../keys";
import { amount, currencySign, ordinal, typedNumber } from "../../model/format";
import { chargeLabel, charges, problemText, reduces, ratesNeeded } from "../../model/money";
import type { SupplyOrder } from "../../model/types";
import { useDesk } from "../../queries/desk";
import { EditableValue } from "../ledger/EditableValue";

/** Деньги заказа: из чего сложилась сумма, по какому курсу и сколько стоит одна штука. */
export function MoneyPanel() {
  const { view } = useDesk();
  if (!view.finance) return <EmptyState icon={Lock} title="Закупку видит админ с «Финансами»" description="Товары и количество можно сверить и без неё." />;
  const orders = view.orders.filter((o) => o.money && o.fields.UPLOAD !== "SKIP");
  return (
    <div className="grid items-start gap-3 lg:grid-cols-2">
      <div className="flex flex-col gap-3">
        <Rates />
        {orders.map((o) => (
          <OrderSum key={o.id} order={o} />
        ))}
        <Freight />
      </div>
      <Units orders={orders} />
    </div>
  );
}

function Row({ label, children, strong }: { label: ReactNode; children: ReactNode; strong?: boolean }) {
  return (
    <div className={cn("flex min-h-10 items-center justify-between gap-4 text-[14px]", strong && "border-t border-[var(--line)] font-bold")}>
      <dt className={cn("min-w-0", !strong && "text-[var(--text-muted)]")}>{label}</dt>
      <dd className="tabular shrink-0 text-right">{children}</dd>
    </div>
  );
}

function OrderSum({ order }: { order: SupplyOrder }) {
  const sum = order.money;
  const currency = order.fields.CURRENCY;
  if (!sum) return null;
  return (
    <section className="panel p-4">
      <h2 className="mb-1 text-[15px] font-semibold">Сумма заказа{order.fields.ORDER_NO ? ` ${order.fields.ORDER_NO}` : ""}</h2>
      <dl>
        <Row label="Товары">{amount(sum.goodsMinor, currency)}</Row>
        {charges(sum).map((a, i) => (
          <Row key={i} label={chargeLabel(a)}>
            {reduces(a) ? "−" : ""}
            {amount(Math.abs(a.amountMinor), currency)}
          </Row>
        ))}
        <Row label="Получается" strong>
          {amount(sum.payableMinor, currency)}
        </Row>
        <Row label="В оригинале">
          <EditableValue field="TOTAL" target={order.id} server={order.fields.TOTAL} kind="money" sign={currencySign(currency)} label="Сумма заказа в оригинале" empty="Не указана" />
        </Row>
      </dl>
      {sum.problems.map((p) => (
        <p key={p} className="mt-2 text-[13px] text-[#F6B84B]">
          {problemText(p)}
        </p>
      ))}
    </section>
  );
}

function Rates() {
  const { view } = useDesk();
  const needed = ratesNeeded(view);
  if (needed.length === 0) return null;
  return (
    <section className="panel p-4">
      <h2 className="mb-1 text-[15px] font-semibold">Курс</h2>
      <dl>
        {needed.map((currency) => (
          <Rate key={currency} currency={currency} />
        ))}
      </dl>
    </section>
  );
}

function Rate({ currency }: { currency: string }) {
  const desk = useDesk();
  const date = desk.view.orders.find((o) => o.fields.CURRENCY === currency && o.fields.ORDERED_ON)?.fields.ORDERED_ON ?? null;
  const value = desk.value("RATE", currency, desk.view.rates[currency]);
  const offered = useQuery({ queryKey: supplyKeys.rate(currency, date), queryFn: () => suppliesApi.rate(desk.view.id, currency, date), enabled: desk.editable && value === "", retry: false, ...QUERY_PRESETS.static });
  return (
    <>
      <Row label={`За ${currencySign(currency)}1`}>
        <EditableValue field="RATE" target={currency} server={desk.view.rates[currency]} kind="rate" sign="₴" label={`Курс ${currency}`} empty="Не указан" />
      </Row>
      {value === "" && offered.data && (
        <Button size="sm" onClick={() => desk.edit("RATE", currency, offered.data.rate, desk.view.rates[currency])}>
          Взять курс НБУ {typedNumber(offered.data.rate)}
        </Button>
      )}
    </>
  );
}

const FREIGHT = [
  { value: "INCLUDED", label: "Уже в сумме заказа" },
  { value: "FREE", label: "Бесплатная" },
  { value: "WAITING", label: "Счёт придёт позже" },
  { value: "INVOICED", label: "Счёт уже есть" },
  { value: "UNKNOWN", label: "Пока неизвестно" },
];

function Freight() {
  const desk = useDesk();
  const value = desk.value("FREIGHT", "", desk.view.fields.FREIGHT);
  return (
    <section className="panel p-4">
      <h2 className="mb-2 text-[15px] font-semibold">Международная доставка</h2>
      {desk.editable ? (
        <Select value={value} options={FREIGHT} placeholder="Не указана" onChange={(v) => desk.edit("FREIGHT", "", v, desk.view.fields.FREIGHT)} />
      ) : (
        <p className="text-[14px]">{FREIGHT.find((f) => f.value === value)?.label ?? "Не указана"}</p>
      )}
      {value === "WAITING" && (
        <div className="mt-2 flex items-center justify-between gap-3 text-[14px]">
          <span className="text-[var(--text-muted)]">Напомнить о счёте</span>
          <EditableValue field="FREIGHT_DUE" target="" server={desk.view.fields.FREIGHT_DUE} kind="date" label="Когда ждём счёт" empty="Через неделю" />
        </div>
      )}
      {(value === "WAITING" || value === "INVOICED") && <p className="mt-2 text-[13px] text-[var(--text-muted)]">Сумму внесёте после фиксации заказа: она добавится к закупке каждой штуки.</p>}
    </section>
  );
}

function Units({ orders }: { orders: readonly SupplyOrder[] }) {
  const { pairs } = useDesk();
  const lines = pairs.filter((p) => p.state !== "off" && orders.includes(p.order));
  return (
    <section className="panel p-4">
      <h2 className="text-[15px] font-semibold">Закупка за единицу</h2>
      <p className="mb-1 text-[13px] text-[var(--text-muted)]">Со скидками и расходами из этого заказа</p>
      <dl>
        {lines.map(({ no, position: p }) => (
          <Row key={p.id} label={`${ordinal(no)} · ${p.titleRu ?? p.title ?? "Без названия"}`}>
            {p.price?.netUahMinor != null && p.qty ? money(Math.round(p.price.netUahMinor / p.qty)) : "—"}
          </Row>
        ))}
      </dl>
    </section>
  );
}
