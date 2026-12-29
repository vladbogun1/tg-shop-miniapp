"use client";

/** Что изменится в магазине: слева что приехало, справа что станет, под каждой позицией — её цена. */
import { Check, CircleAlert } from "lucide-react";
import { useState } from "react";
import { QueryState } from "@/components/ui/QueryState";
import { cn } from "@/lib/cn";
import { Image } from "@/lib/image";
import { money } from "@shop/core/money";
import { suppliesApi } from "../../api";
import { UNKNOWN } from "../../model/count";
import { plural, units } from "../../model/format";
import { asideReason, planOf, receiptOf, type PriceWay, type Receipt, type ReceivePlan } from "../../model/receipt";
import type { SupplyBoxHead, SupplyReceiptPreview, SupplyReceiptRow } from "../../model/types";
import { useDesk } from "../../queries/desk";
import { useReceipt, useStage } from "../../queries/receiving";
import { ActionBar } from "../common/ActionBar";
import { PriceBar } from "./PriceBar";
import { RecountStep } from "./RecountStep";
import { StageHeader } from "./StageHeader";

interface Props {
  box: SupplyBoxHead;
  /** Приход уже отправлен. */
  paused: boolean;
  onReceive(plan: ReceivePlan): void;
}

export function ReceiptStep({ box, paused, onReceive }: Props) {
  const [, setStage] = useStage();
  const receipt = useReceipt(box.id, paused);
  // Список на пересчёт держим, пока человек не скажет «Готово»: сервер убирает товар, как только число записано.
  const [again, setAgain] = useState<string[] | null>(null);
  // Расчёт с прошлого захода не показываем: пересчёт с тех пор могли поправить.
  const data = receipt.isFetchedAfterMount ? receipt.data : undefined;
  if (again === null && data && data.recount.length > 0) setAgain(data.recount);

  return (
    <>
      <StageHeader title={again ? "Проверим пересчёт" : "Что изменится в магазине"} back="Изменить пересчёт" onBack={() => setStage("count")} box={box} />
      {again ? (
        <RecountStep
          box={box}
          goods={again}
          onDone={async () => {
            await receipt.refetch({ throwOnError: true });
            setAgain(null);
          }}
        />
      ) : (
        <QueryState isLoading={!data && !receipt.isError} isError={receipt.isError && !data} error={receipt.error} refetch={() => void receipt.refetch()} loadingLabel="Сравниваем с заказом">
          {data && <Preview box={box} preview={data} fetching={receipt.isFetching} onReceive={onReceive} />}
        </QueryState>
      )}
    </>
  );
}

function Preview({ box, preview, fetching, onReceive }: { box: SupplyBoxHead; preview: SupplyReceiptPreview; fetching: boolean; onReceive(plan: ReceivePlan): void }) {
  const r = receiptOf(preview.rows);
  return (
    <>
      <Totals preview={preview} receipt={r} />
      {r.rows.length > 0 && <People receipt={r} />}
      {r.priced.length > 0 && (
        <div className="mb-2 mt-5 flex flex-wrap items-baseline justify-between gap-x-3">
          <h2 className="font-display text-[17px] font-bold">Проверьте цену каждого товара</h2>
          <span className="tabular text-[13px] text-[var(--text-muted)]" aria-live="polite">
            {r.priced.length - r.open.length} из {r.priced.length}
          </span>
        </div>
      )}
      {r.rows.length > 0 && (
        <div className="grid grid-cols-2 px-3 pb-2 text-[12px] font-semibold text-[var(--text-muted)] md:px-4">
          <span>Приехало</span>
          <span className="pl-3 md:pl-4">После прихода</span>
        </div>
      )}
      <div className="flex flex-col gap-2.5">
        {r.rows.map((row) => (
          <Row key={row.goods} box={box.id} row={row} rows={preview.rows} />
        ))}
      </div>
      <Waiting rows={r.waiting} />
      <Accept box={box} preview={preview} receipt={r} fetching={fetching} onReceive={onReceive} />
    </>
  );
}

function Totals({ preview, receipt }: { preview: SupplyReceiptPreview; receipt: Receipt }) {
  const cells: [string, number][] = [
    ["В коробке", receipt.counted],
    ["Зачислим", preview.accepted],
    ["Отложим", preview.putAside],
    ["Ещё в пути", preview.waiting],
  ];
  const empty = receipt.counted === 0;
  const aside = preview.putAside > 0;
  return (
    <section className="panel mb-2.5 p-4">
      <dl className="grid grid-cols-4 gap-2">
        {cells.map(([name, n]) => (
          <div key={name} className="min-w-0">
            <dt className="text-[12px] leading-tight text-[var(--text-muted)]">{name}</dt>
            <dd className={cn("tabular font-display text-[22px] font-bold", name === "Отложим" && n > 0 && "text-[#F6B84B]")}>{n}</dd>
          </div>
        ))}
      </dl>
      <div className="mt-3 flex items-start gap-2 text-[13px] leading-snug">
        {empty || aside ? <CircleAlert className="mt-0.5 h-4 w-4 shrink-0 text-[#F6B84B]" aria-hidden /> : <Check className="mt-0.5 h-4 w-4 shrink-0 text-[#54D98A]" aria-hidden />}
        <span>
          <b>{empty ? "В коробке не отмечено ни одного товара. " : aside ? `Отдельно отложим ${units(preview.putAside)} ` : "Лишнего нет. "}</b>
          {empty
            ? "Остатки не изменятся. Можно вернуться к пересчёту."
            : aside
              ? "Спорные единицы не попадут в доступный остаток."
              : preview.waiting > 0
                ? "Остальное продолжаем ждать."
                : "Количество совпадает с оставшимся заказом."}
        </span>
      </div>
    </section>
  );
}

function People({ receipt }: { receipt: Receipt }) {
  const { heldPeople, messages } = receipt;
  return (
    <section className="panel mb-2.5 p-4 text-[13px] leading-snug">
      <b className="block text-[14px]">{heldPeople > 0 ? `Бронь получит ${heldPeople} ${plural(heldPeople, "человек", "человека", "человек")}` : "Новых броней нет"}</b>
      {messages > 0 && <span className="text-[var(--text-muted)]">Сообщений покупателям: {messages}. Они уйдут через 15 секунд после зачисления, до этого его можно отменить.</span>}
    </section>
  );
}

function Row({ box, row, rows }: { box: string; row: SupplyReceiptRow; rows: readonly SupplyReceiptRow[] }) {
  const { price } = row;
  const desk = useDesk();
  const say = async (way: PriceWay, priceMinor: number | null) => {
    const choice = { goods: row.goods, way, priceMinor, seen: price?.seen ?? "" };
    return (await desk.act("price", { box, choice }, (head) => suppliesApi.price(desk.view.id, box, choice, head), true)) !== null;
  };
  const aside = row.putAside > 0;
  const comes = row.accepted > 0;
  return (
    <article id={`receipt-${row.goods}`} className="scroll-mt-20 overflow-hidden rounded-[var(--r-lg)] border border-[var(--line)] bg-[var(--surface)] shadow-[var(--shadow-1)]">
      <div className="grid grid-cols-2">
        <Came row={row} />
        <div className="min-w-0 p-3 md:p-4">
          <span className={cn("font-display text-[12px] font-semibold", comes ? "text-[#54D98A]" : "text-[#F6B84B]")}>{comes ? `Зачислим ${row.accepted}` : "Не зачислим"}</span>
          {aside && <span className="block text-[12px] text-[#F6B84B]">Отложим {row.putAside}</span>}
          {!row.goods.startsWith(UNKNOWN) && <Stock row={row} />}
          {comes && <span className="mt-2 block text-[12px] leading-snug text-[var(--text-muted)]">{row.shown ? "Виден на сайте" : "Скрыт с сайта"}</span>}
          {row.heldPeople > 0 && <span className="block text-[12px] leading-snug text-[var(--text-muted)]">Бронь на {units(row.heldQty)}</span>}
        </div>
      </div>
      {price && <PriceBar row={row} price={price} rows={rows} busy={desk.lane.acting !== null} onSay={say} />}
    </article>
  );
}

/** Левая половина: что лежало в коробке. */
function Came({ row }: { row: SupplyReceiptRow }) {
  const aside = row.putAside > 0;
  return (
    <div className="min-w-0 bg-[#FAFAFA] p-3 text-[#232326] md:p-4">
      <span className="font-display text-[12px] font-semibold text-[#6D6D73]">{aside ? "Есть расхождение" : "В коробке"}</span>
      <Image imageKey={row.picture} alt="" size={200} className="my-2 h-[74px] w-[74px] rounded-[var(--r-md)]" />
      <b className="block break-words text-[13px] font-semibold leading-snug md:text-[15px]">{row.title ?? "Товар удалён из каталога"}</b>
      {row.variant && <span className="block text-[13px] text-[#6D6D73]">{row.variant}</span>}
      <b className="tabular mt-2 block font-display text-[17px]">{units(row.counted ?? 0)}</b>
      <span className="block text-[12px] leading-snug text-[#6D6D73]">{cameNote(row)}</span>
    </div>
  );
}

function cameNote(row: SupplyReceiptRow): string {
  if (row.putAside > 0) return asideReason(row);
  if (row.damaged > 0) return `Из них брак ${row.damaged}`;
  const unit = row.price?.unitMinor ?? null;
  return unit === null ? "" : `Закупка ${money(unit)}`;
}

function Stock({ row }: { row: SupplyReceiptRow }) {
  const lines: [string, string][] = [["Склад", row.stockBefore === row.stockAfter ? String(row.stockAfter) : `${row.stockBefore} → ${row.stockAfter}`]];
  if (row.accepted > 0) lines.push(["Свободно", String(row.free)]);
  return (
    <dl className="mt-2 flex flex-col gap-1">
      {lines.map(([name, value]) => (
        <div key={name} className="flex flex-wrap items-baseline justify-between gap-x-2">
          <dt className="text-[12px] text-[var(--text-muted)]">{name}</dt>
          <dd className="tabular font-display text-[17px] font-bold">{value}</dd>
        </div>
      ))}
    </dl>
  );
}

function Waiting({ rows }: { rows: readonly SupplyReceiptRow[] }) {
  if (rows.length === 0) return null;
  return (
    <section className="mt-5">
      <h2 className="mb-2 font-display text-[17px] font-bold">Продолжаем ждать</h2>
      <ul className="panel divide-y divide-[var(--line)] px-4">
        {rows.map((r) => (
          <li key={r.goods} className="flex items-center justify-between gap-3 py-3 text-[13px]">
            <span className="min-w-0">
              <b className="block break-words text-[14px] font-semibold leading-snug">{[r.title ?? "Товар удалён из каталога", r.variant].filter(Boolean).join(" · ")}</b>
              <span className="text-[var(--text-muted)]">{r.counted ? "Приехала часть" : "Не было в коробке"}</span>
            </span>
            <span className="tabular shrink-0 font-display font-bold">{units(r.waiting)}</span>
          </li>
        ))}
      </ul>
    </section>
  );
}

function Accept({ box, preview, receipt, fetching, onReceive }: { box: SupplyBoxHead; preview: SupplyReceiptPreview; receipt: Receipt; fetching: boolean; onReceive(plan: ReceivePlan): void }) {
  const desk = useDesk();
  const [, setStage] = useStage();
  if (receipt.counted === 0) return <ActionBar action="Вернуться к пересчёту" note="Пустая коробка не меняет остатки" onAction={() => setStage("count")} />;
  const first = receipt.open[0];
  if (first) {
    const n = receipt.open.length;
    return (
      <ActionBar
        action="К следующей цене"
        note={`Осталось подтвердить ${n} ${plural(n, "цену", "цены", "цен")}`}
        onAction={() => document.getElementById(`receipt-${first.goods}`)?.scrollIntoView({ block: "center", behavior: "smooth" })}
      />
    );
  }
  const { token } = preview;
  const nothingIn = preview.accepted === 0;
  const busy = fetching || desk.settling || desk.lane.acting !== null;
  return (
    <ActionBar
      action={!nothingIn ? `Зачислить ${units(preview.accepted)}` : preview.putAside > 0 ? "Отложить спорные товары" : "Записать брак"}
      note={nothingIn ? "Зачисления на склад не будет" : "Цены подтверждены"}
      loading={busy}
      disabled={token === null || desk.save !== "saved"}
      onAction={() => token !== null && onReceive(planOf(box, token, preview))}
    />
  );
}
