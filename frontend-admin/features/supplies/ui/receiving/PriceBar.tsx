"use client";

import { Check } from "lucide-react";
import { useState } from "react";
import { cn } from "@/lib/cn";
import { money } from "@shop/core/money";
import { Button } from "@shop/ui/admin-button";
import { suppliesApi } from "../../api";
import { agreedPrice, priceButtons, priceNotes, typedPrice, type PriceWay } from "../../model/receipt";
import type { SupplyReceiptPrice, SupplyReceiptRow } from "../../model/types";
import { useDesk } from "../../queries/desk";

/** Цена продажи одной позиции: подтверждает человек, по одной, и зелёной строка становится только после сервера. */
export function PriceBar({ box, row, price, rows }: { box: string; row: SupplyReceiptRow; price: SupplyReceiptPrice; rows: readonly SupplyReceiptRow[] }) {
  const desk = useDesk();
  const [changing, setChanging] = useState(false);
  const [own, setOwn] = useState<string | null>(null);
  const [sending, setSending] = useState(false);
  const agreed = agreedPrice(row, rows);
  const busy = desk.lane.acting !== null;

  const say = async (way: PriceWay, priceMinor: number | null) => {
    setSending(true);
    const choice = { goods: row.goods, way, priceMinor, seen: price.seen };
    const done = await desk.act("price", { box, choice }, (head) => suppliesApi.price(desk.view.id, box, choice, head), true);
    setSending(false);
    if (!done) return;
    setChanging(false);
    setOwn(null);
  };

  if (agreed !== null && !changing) {
    return (
      <div className="flex min-h-14 items-center justify-between gap-3 border-t border-[#2F5A41] bg-[#1A2A20] px-3 py-2 md:px-4">
        <div className="flex min-w-0 items-start gap-2">
          <Check className="mt-1 h-4 w-4 shrink-0 text-[#54D98A]" aria-hidden />
          <div className="min-w-0">
            <b className="tabular font-display text-[17px]">{money(agreed)}</b>
            <Notes row={row} minor={agreed} />
          </div>
        </div>
        <Button variant="ghost" size="sm" className="pointer-coarse:min-h-11" disabled={busy} onClick={() => setChanging(true)}>
          Изменить
        </Button>
      </div>
    );
  }

  const conflict = price.decision !== null && agreed === null;
  const typed = own === null ? null : typedPrice(own);
  return (
    <div className="flex flex-col gap-2 border-t border-[var(--line)] bg-[#202022] px-3 py-3 md:px-4">
      <div className="flex flex-wrap items-baseline justify-between gap-x-3 text-[13px]">
        <b>Цена продажи?</b>
        {price.unitMinor !== null && <span className="text-[var(--text-muted)]">Закупка {money(price.unitMinor)}</span>}
      </div>
      {conflict && <span className="text-[12px] leading-snug text-[#F6B84B]">У вариантов одного товара должна быть одна цена. Подтвердите её и здесь</span>}
      {own === null ? (
        <div className="flex flex-wrap gap-2">
          {priceButtons(row, rows).map((b) => (
            <Button key={b.way} variant="surface" className="min-h-11 flex-1 whitespace-nowrap sm:flex-none" disabled={busy} loading={sending} onClick={() => void say(b.way, b.way === "MANUAL" ? b.minor : null)}>
              {b.label} {money(b.minor)}
            </Button>
          ))}
          <Button variant="ghost" className="min-h-11" disabled={busy} onClick={() => setOwn("")}>
            Своя
          </Button>
        </div>
      ) : (
        <form
          className="flex flex-col gap-1.5"
          onSubmit={(e) => {
            e.preventDefault();
            if (typed !== null) void say("MANUAL", typed);
          }}
        >
          <div className="flex gap-2">
            <input
              autoFocus
              inputMode="decimal"
              value={own}
              onChange={(e) => setOwn(e.target.value)}
              aria-label={`Своя цена: ${row.title ?? "товар"}`}
              placeholder="Цена, ₴"
              className="focusable min-h-11 w-full min-w-0 rounded-[var(--r-md)] border border-[var(--line-strong)] bg-[var(--surface)] px-3 font-display text-[17px] font-bold sm:max-w-[180px]"
            />
            <Button type="submit" variant="surface" className="min-h-11" disabled={typed === null || busy} loading={sending}>
              Подтвердить
            </Button>
            <Button variant="ghost" className="min-h-11" onClick={() => setOwn(null)}>
              Назад
            </Button>
          </div>
          {typed !== null && <Notes row={row} minor={typed} />}
        </form>
      )}
    </div>
  );
}

function Notes({ row, minor }: { row: SupplyReceiptRow; minor: number }) {
  return (
    <span className="flex flex-wrap gap-x-2 text-[12px] leading-snug text-[var(--text-muted)]">
      {priceNotes(row, minor, money).map((n) => (
        <span key={n.text} className={cn(n.warn && "text-[#F6B84B]")}>
          {n.text}
        </span>
      ))}
    </span>
  );
}
