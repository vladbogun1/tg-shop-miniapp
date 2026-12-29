"use client";

/** Зафиксированный заказ: где он едет, какие коробки уже приняты и что ещё ждём. */
import { PackageCheck, PackageOpen, Truck, Undo2 } from "lucide-react";
import { useEffect, useMemo, useState } from "react";
import { SegmentedControl } from "@/components/ui/SegmentedControl";
import { Tabs } from "@/components/ui/Tabs";
import { cn } from "@/lib/cn";
import { formatDayMonth, nowMs } from "@shop/core/time";
import { Button } from "@shop/ui/admin-button";
import { toast } from "@shop/ui/toast";
import { suppliesApi } from "../../api";
import { boxText, orderState, orderSums } from "../../model/shipment";
import type { SupplyTransportRequest } from "../../model/types";
import { useDesk } from "../../queries/desk";
import { useShelf } from "../../queries/result";
import { useTakingBack } from "../../queries/issues";
import { type Undoable } from "../../queries/receiving";
import { useUrlChoice } from "../../queries/use-url-param";
import { StuckEdits } from "../common/StuckEdits";
import { SupplyHeader } from "../common/SupplyHeader";
import { DocumentsPanel } from "../documents/DocumentsPanel";
import { OriginalViewer, type OriginalAt } from "../documents/OriginalViewer";
import type { PairActions } from "../ledger/pair-actions";
import { PairLedger } from "../ledger/PairLedger";
import { CorrectionSheet } from "../result/CorrectionSheet";
import { CostsPanel } from "../result/CostsPanel";
import { HistoryPanel } from "../result/HistoryPanel";
import { MoneyTiles } from "../result/MoneyTiles";
import { NextStep } from "../result/NextStep";
import { SalesPanel } from "../result/SalesPanel";
import { ShelfList } from "../result/ShelfList";
import { ShelfSheet } from "../result/ShelfSheet";
import { BoxSheet } from "./BoxSheet";
import { PutAside } from "./PutAside";

const TABS = ["all", "money", "sales", "docs", "history"] as const;
type Tab = (typeof TABS)[number];
const nothing = () => undefined;

export function ShipmentStep({ undo, onForget }: { undo: Undoable | null; onForget: () => void }) {
  const { view } = useDesk();
  const [card, setCard] = useState<string | null>(null);
  const shelf = useShelf();
  const cards = shelf.data ?? [];
  const placed = view.phase === "FIXED" || view.phase === "PARTIAL" || view.phase === "RECEIVED";
  return (
    <>
      <SupplyHeader />
      <StuckEdits />
      {undo && <UndoBar undo={undo} onForget={onForget} />}
      <StateCard />
      {view.boxes
        .filter((b) => b.state === "POSTED" && b.putAside > 0)
        .map((b) => (
          <PutAside key={b.id} box={b} />
        ))}
      {view.finance && <MoneyTiles />}
      {placed && <ShelfList cards={cards} onOpen={setCard} />}
      <Details onCard={setCard} />
      <NextStep shelf={cards} onCard={setCard} />
      {card !== null && <ShelfSheet key={card} productId={card} card={cards.find((c) => c.productId === card)} onClose={() => setCard(null)} />}
    </>
  );
}

function Details({ onCard }: { onCard(productId: string | null): void }) {
  const { view, pairs } = useDesk();
  const [chosen, setTab] = useUrlChoice<Tab>("tab", TABS);
  // Ссылка на деньги, открытая без права «Финансы», ведёт к товарам.
  const tab: Tab = !view.finance && (chosen === "money" || chosen === "sales") ? "all" : chosen;
  const [original, setOriginal] = useState<OriginalAt | null>(null);
  const [correcting, setCorrecting] = useState<string | null>(null);
  const wrong = pairs.find((p) => p.position.id === correcting);
  const actions = useMemo<PairActions>(
    () => ({
      onAsk: nothing,
      onPick: nothing,
      onCard: (p) => onCard(p.position.card?.productId ?? null),
      onCorrect: (p) => setCorrecting(p.position.id),
      onOriginal: (p) => {
        const place = p.position.places[0];
        if (place) setOriginal(place);
      },
    }),
    [onCard],
  );
  return (
    <>
      <Tabs
        className="mb-3 mt-4"
        value={tab}
        onChange={setTab}
        items={[
          { value: "all", label: "Позиции", count: pairs.filter((p) => p.state !== "off").length },
          ...(view.finance ? [{ value: "money" as const, label: "Деньги" }, { value: "sales" as const, label: "Продажи" }] : []),
          { value: "docs", label: "Документы", count: view.orders.reduce((n, o) => n + o.pictures.length, 0) },
          { value: "history", label: "История" },
        ]}
      />
      {tab === "all" && <PairLedger fixed pairs={pairs} actions={actions} />}
      {tab === "money" && <CostsPanel />}
      {tab === "sales" && <SalesPanel />}
      {tab === "docs" && <DocumentsPanel actions={{ onOriginal: setOriginal, onAddPictures: nothing, onAddLine: nothing }} />}
      {tab === "history" && <HistoryPanel />}
      {wrong && <CorrectionSheet pair={wrong} onClose={() => setCorrecting(null)} />}
      {original && <OriginalViewer at={original} onClose={() => setOriginal(null)} />}
    </>
  );
}

const TRANSPORT = [
  { value: "ORDERED", label: "Заказана" },
  { value: "IN_TRANSIT", label: "В пути" },
  { value: "CUSTOMS", label: "На таможне" },
] as const;

function StateCard() {
  const desk = useDesk();
  const { view } = desk;
  const n = orderSums(view);
  const state = orderState(view);
  const Icon = view.phase === "RECEIVED" ? PackageCheck : view.phase === "PARTIAL" || state.onHand ? PackageOpen : Truck;
  const part = (count: number) => ({ transform: `scaleX(${n.units > 0 ? Math.min(1, count / n.units) : 0})` });
  const travels = view.phase === "FIXED" && !state.onHand && !view.boxes.some((b) => b.state === "COUNTING");
  const move = (status: SupplyTransportRequest["status"]) => {
    if (status === view.transport) return;
    // Перевозка передаётся целиком: чего в ней нет, сервер посчитает неизвестным.
    const body = { status, shipment: view.shipment } as SupplyTransportRequest;
    void desk.act("transport", body, (head) => suppliesApi.transport(view.id, body, head), true);
  };
  const boxes = view.boxes.filter((b) => b.state !== "VOID");
  const [opened, setOpened] = useState<string | null>(null);
  const box = boxes.find((b) => b.id === opened);
  return (
    <section className="panel p-4">
      <div className="flex items-start gap-3">
        <Icon className="mt-0.5 h-6 w-6 shrink-0 text-[var(--accent-hi)]" aria-hidden />
        <div className="min-w-0 flex-1">
          <h2 className="font-display text-[18px] font-bold leading-tight">{state.title}</h2>
          {state.counts && (
            <p className="mt-1 text-[13px] leading-snug text-[var(--text-muted)]">
              Зачислено {n.received} из {n.units}
              {n.aside > 0 && <span className="text-[#F6B84B]"> · Отложено {n.aside}</span>}
              {n.waiting > 0 && ` · Ещё ждём ${n.waiting}`}
            </p>
          )}
        </div>
      </div>
      {state.counts && (
        <div aria-hidden className="relative mt-3 h-[7px] overflow-hidden rounded-full bg-[var(--surface-3)]">
          <span className="absolute inset-0 origin-left bg-[#F6B84B] transition-transform duration-500 motion-reduce:transition-none" style={part(n.received + n.aside)} />
          <span className="absolute inset-0 origin-left bg-[#54D98A] transition-transform duration-500 motion-reduce:transition-none" style={part(n.received)} />
        </div>
      )}
      {travels && (
        <div className="mt-4">
          <SegmentedControl value={view.transport} options={[...TRANSPORT]} onChange={move} />
        </div>
      )}
      {(boxes.length > 0 || state.next) && (
        <ul className="mt-4 flex flex-wrap gap-2 text-[13px]">
          {boxes.map((b) => (
            <li key={b.id}>
              <button
                type="button"
                disabled={b.state !== "POSTED" && b.state !== "REVERSED"}
                onClick={() => setOpened(b.id)}
                className={cn("focusable min-h-11 rounded-[var(--r-md)] border border-[var(--line)] bg-[var(--surface-2)] px-3 py-2 text-left enabled:hover:bg-[var(--surface-hover)]", b.state === "REVERSED" && "opacity-60")}
              >
                <b className="block">
                  Коробка №{b.no} · {formatDayMonth(b.receivedAt)}
                </b>
                <span className="text-[var(--text-muted)]">{boxText(b)}</span>
              </button>
            </li>
          ))}
          {state.next && (
            <li className="rounded-[var(--r-md)] border border-dashed border-[var(--line-strong)] px-3 py-2">
              <b className="block">Следующая коробка</b>
              <span className="text-[var(--text-muted)]">{state.next}</span>
            </li>
          )}
        </ul>
      )}
      {box && <BoxSheet box={box} onClose={() => setOpened(null)} />}
    </section>
  );
}

function UndoBar({ undo, onForget }: { undo: Undoable; onForget: () => void }) {
  const taking = useTakingBack();
  const { until } = undo;
  const { busy } = taking;
  useEffect(() => {
    if (busy) return;
    const timer = window.setTimeout(onForget, Math.max(0, until - nowMs()));
    return () => window.clearTimeout(timer);
  }, [until, onForget, busy]);
  const back = async () => {
    if (!(await taking.box(undo.box, "Отменили сразу после зачисления"))) return;
    toast.info("Приход отменён. Пересчёт сохранился");
    onForget();
  };
  return (
    <div role="status" className="mb-2.5 flex min-h-14 items-center justify-between gap-3 rounded-[var(--r-lg)] border border-[#2F5A41] bg-[#1A2A20] px-4 py-2 text-[14px]">
      <b>Коробка №{undo.no} зачислена</b>
      <Button variant="surface" className="min-h-11" icon={<Undo2 className="h-4 w-4" />} loading={busy} onClick={() => void back()}>
        Отменить
      </Button>
    </div>
  );
}
