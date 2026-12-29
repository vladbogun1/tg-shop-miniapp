"use client";

/** Срок и предзаказ одной строкой каждый: видно, что сейчас, нажатие открывает правку. */
import { ChevronRight } from "lucide-react";
import { preorderText, termText } from "../../model/order";
import { useDesk } from "../../queries/desk";
import type { OrderSheet } from "./OrderSheets";

export function OrderFacts({ onOpen }: { onOpen(sheet: OrderSheet): void }) {
  const { view } = useDesk();
  if (view.phase !== "FIXED" && view.phase !== "PARTIAL") return null;
  const { carrier, tracking } = view.shipment ?? {};
  return (
    <div className="mt-4 grid gap-2 sm:grid-cols-2">
      <Fact label="Когда приедет" value={termText(view.shipment)} note={[carrier, tracking].filter(Boolean).join(" · ")} onClick={() => onOpen({ step: "TERM" })} />
      {view.preorder && <Fact label="Предзаказ" value={preorderText(view.preorder)} note="" onClick={() => onOpen({ step: "PREORDER" })} />}
    </div>
  );
}

function Fact({ label, value, note, onClick }: { label: string; value: string; note: string; onClick(): void }) {
  return (
    <button type="button" onClick={onClick} className="focusable flex min-h-14 items-center justify-between gap-2 rounded-[var(--r-md)] border border-[var(--line)] bg-[var(--surface-2)] px-3 py-2 text-left text-[14px] leading-snug hover:bg-[var(--surface-hover)]">
      <span className="min-w-0">
        <span className="block text-[12px] text-[var(--text-muted)]">{label}</span>
        <b className="block font-semibold">{value}</b>
        {note && <span className="block break-words text-[13px] text-[var(--text-muted)]">{note}</span>}
      </span>
      <ChevronRight className="h-4 w-4 shrink-0 text-[var(--text-muted)]" aria-hidden />
    </button>
  );
}
