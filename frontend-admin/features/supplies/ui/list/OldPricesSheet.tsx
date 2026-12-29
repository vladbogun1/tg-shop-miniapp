"use client";

/** Перед записью закупки: сколько штук она касается и как изменится прибыль с уже проданных. */
import { useState } from "react";
import { Skeleton } from "@/components/ui/Skeleton";
import { errorMessage } from "@shop/core/errors";
import { money } from "@shop/core/money";
import { Button } from "@shop/ui/admin-button";
import { Modal } from "@shop/ui/overlay";
import { positions, units } from "../../model/format";
import type { SupplyOldPrice, SupplyOldPricesPreview } from "../../model/types";
import { useOldPricesPreview, useWriteOldPrices } from "../../queries/old-stock";
import { ReasonField } from "../common/ReasonField";
import { SumRow } from "../common/SumRow";

const REASONS = ["Нашли накладную", "Раньше вписали с ошибкой", "Товар достался бесплатно"];

export function OldPricesSheet({ prices, over, onDone, onClose }: { prices: SupplyOldPrice[]; over: number; onDone(): void; onClose(): void }) {
  const [reason, setReason] = useState("");
  const { busy, send } = useWriteOldPrices(onDone);
  const preview = useOldPricesPreview(prices, busy);
  const data = preview.data;
  const token = preview.isFetching ? null : (data?.token ?? null);
  const ready = token !== null && !(data?.reasonNeeded && reason.trim() === "");
  return (
    <Modal
      open
      onClose={onClose}
      title="Записать закупку?"
      size="dialog"
      backClose="supply-old-prices"
      footer={
        <Button variant="accent" size="lg" className="min-h-[52px] w-full" disabled={!ready} loading={busy} onClick={() => token && send(prices, reason, token)}>
          Записать
        </Button>
      }
    >
      <div className="flex flex-col gap-3 text-[14px] leading-snug">
        {over > 0 && (
          <p className="rounded-[var(--r-md)] border border-[#77542A] bg-[#2A211A] p-3 text-[#F4CA83]">
            У {over} {over === 1 ? "позиции" : "позиций"} закупка не ниже цены продажи. Проверьте, что это цена за одну штуку.
          </p>
        )}
        {preview.isError ? (
          <div className="flex flex-wrap items-center justify-between gap-2">
            <span role="alert">{errorMessage(preview.error, undefined, "Не удалось рассчитать")}</span>
            <Button onClick={() => void preview.refetch()}>Повторить</Button>
          </div>
        ) : data ? (
          <Impact count={prices.length} data={data} />
        ) : (
          <Skeleton className="h-[150px] w-full" />
        )}
        {data?.reasonNeeded && <ReasonField reasons={REASONS} value={reason} onChange={setReason} />}
      </div>
    </Modal>
  );
}

function Impact({ count, data }: { count: number; data: SupplyOldPricesPreview }) {
  return (
    <section aria-label="Что изменится" className="panel px-3 py-2">
      <dl>
        <SumRow label="Товары">{positions(count)}</SumRow>
        <SumRow label="На складе">{units(data.units)}</SumRow>
        {data.reserved > 0 && <SumRow label="Отложено покупателям">{units(data.reserved)}</SumRow>}
        {data.sold > 0 && <SumRow label="Уже продано">{units(data.sold)}</SumRow>}
        {data.sold > 0 && (
          <SumRow label="Прибыль с проданных" strong>
            {profit(data.profitBeforeMinor, data.profitAfterMinor)}
          </SumRow>
        )}
      </dl>
      <p className="border-t border-[var(--line)] pt-2 text-[13px] text-[var(--text-muted)]">Цены для покупателей и оплаченные заказы не изменятся.</p>
    </section>
  );
}

const told = (minor: number | null) => (minor === null ? "не посчитана" : money(minor));
const profit = (before: number | null, after: number | null) => (before === after ? told(after) : `${told(before)} → ${told(after)}`);
