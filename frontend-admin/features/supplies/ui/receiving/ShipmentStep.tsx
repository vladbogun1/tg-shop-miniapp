"use client";

/** Зафиксированный заказ: где он едет, какие коробки уже приняты и что ещё ждём. */
import { CircleAlert, PackageCheck, PackageOpen, Truck, Undo2 } from "lucide-react";
import { useEffect, useMemo, useState } from "react";
import { SegmentedControl } from "@/components/ui/SegmentedControl";
import { Tabs } from "@/components/ui/Tabs";
import { cn } from "@/lib/cn";
import { formatDayMonth, nowMs } from "@shop/core/time";
import { Button } from "@shop/ui/admin-button";
import { toast } from "@shop/ui/toast";
import { suppliesApi } from "../../api";
import { units } from "../../model/format";
import { asideKind, boxText, orderState, orderSums } from "../../model/shipment";
import type { SupplyBoxHead, SupplyTransportRequest } from "../../model/types";
import { useDesk } from "../../queries/desk";
import { useBoxResult, useStage, type Undoable } from "../../queries/receiving";
import { useUrlChoice } from "../../queries/use-url-param";
import { ActionBar } from "../common/ActionBar";
import { StuckEdits } from "../common/StuckEdits";
import { SupplyHeader } from "../common/SupplyHeader";
import { DocumentsPanel } from "../documents/DocumentsPanel";
import { OriginalViewer, type OriginalAt } from "../documents/OriginalViewer";
import type { PairActions } from "../ledger/pair-actions";
import { PairLedger } from "../ledger/PairLedger";

const TABS = ["all", "docs"] as const;
const nothing = () => undefined;

export function ShipmentStep({ undo, onForget }: { undo: Undoable | null; onForget: () => void }) {
  const { view, pairs } = useDesk();
  const [tab, setTab] = useUrlChoice<(typeof TABS)[number]>("tab", TABS);
  const [original, setOriginal] = useState<OriginalAt | null>(null);
  const actions = useMemo<PairActions>(
    () => ({
      onAsk: nothing,
      onPick: nothing,
      onCard: nothing,
      onOriginal: (p) => {
        const place = p.position.places[0];
        if (place) setOriginal(place);
      },
    }),
    [],
  );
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
      <Tabs
        className="mb-3 mt-4"
        value={tab}
        onChange={setTab}
        items={[
          { value: "all", label: "Позиции", count: pairs.filter((p) => p.state !== "off").length },
          { value: "docs", label: "Документы", count: view.orders.reduce((n, o) => n + o.pictures.length, 0) },
        ]}
      />
      {tab === "docs" ? <DocumentsPanel actions={{ onOriginal: setOriginal, onAddPictures: nothing, onAddLine: nothing }} /> : <PairLedger fixed pairs={pairs} actions={actions} />}
      <Next />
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
            <li key={b.id} className={cn("rounded-[var(--r-md)] border border-[var(--line)] bg-[var(--surface-2)] px-3 py-2", b.state === "REVERSED" && "opacity-60")}>
              <b className="block">
                Коробка №{b.no} · {formatDayMonth(b.receivedAt)}
              </b>
              <span className="text-[var(--text-muted)]">{boxText(b)}</span>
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
    </section>
  );
}

function PutAside({ box }: { box: SupplyBoxHead }) {
  const result = useBoxResult(box.id);
  const items = (result.data?.putAside ?? []).filter((x) => x.left + x.leftDamaged > 0);
  return (
    <section className="mt-2.5 rounded-[var(--r-lg)] border border-[#77542A] bg-[#2A211A] p-4 text-[13px] leading-snug">
      <div className="flex items-start gap-2">
        <CircleAlert className="mt-0.5 h-4 w-4 shrink-0 text-[#F6B84B]" aria-hidden />
        <div className="min-w-0 flex-1">
          <b className="block text-[14px]">
            Отложено {units(box.putAside)} · коробка №{box.no}
          </b>
          <ul className="mt-2 flex flex-col gap-1.5">
            {items.map((x) => (
              <li key={x.id} className="break-words">
                {units(x.left + x.leftDamaged)} · {[x.title ?? "Товар удалён из каталога", x.variant].filter(Boolean).join(" · ")} <span className="text-[#D9B98A]">{asideKind(x.kind)}</span>
              </li>
            ))}
          </ul>
          <p className="mt-2 text-[#D9B98A]">Отложенные единицы недоступны для продажи. Остальные товары можно принимать дальше.</p>
        </div>
      </div>
    </section>
  );
}

function UndoBar({ undo, onForget }: { undo: Undoable; onForget: () => void }) {
  const desk = useDesk();
  const { until } = undo;
  const busy = desk.lane.acting !== null;
  useEffect(() => {
    if (busy) return;
    const timer = window.setTimeout(onForget, Math.max(0, until - nowMs()));
    return () => window.clearTimeout(timer);
  }, [until, onForget, busy]);
  const back = async () => {
    const done = await desk.act("reverse", { box: undo.box }, (head) => suppliesApi.reverseBox(desk.view.id, undo.box, "Отменили сразу после зачисления", head));
    if (!done) return;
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

function Next() {
  const desk = useDesk();
  const { view } = desk;
  const [, setStage] = useStage();
  if (view.nextAction !== "RECEIVE") return null;
  const counting = view.boxes.some((b) => b.state === "COUNTING");
  const open = async () => {
    const done = await desk.act("open", undefined, (head) => suppliesApi.openBox(view.id, null, head), true);
    if (done) setStage("count");
  };
  return (
    <ActionBar
      action={counting ? "Продолжить пересчёт" : "Получить коробку"}
      note={view.sums.received > 0 ? `На склад зачислено ${units(view.sums.received)}` : "Зачислим только то, что вы пересчитаете"}
      loading={desk.lane.acting !== null || desk.settling}
      onAction={() => (counting ? setStage("count") : void open())}
    />
  );
}
