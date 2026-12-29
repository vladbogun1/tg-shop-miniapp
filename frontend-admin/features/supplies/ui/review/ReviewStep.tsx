"use client";

/** Сверка заказа: слева что купили, справа что это в магазине, внизу одно следующее действие. */
import { ImagePlus, PencilLine, Trash2, Undo2 } from "lucide-react";
import { useMemo, useState } from "react";
import { ActionMenu, type MenuItem } from "@/components/ui/ActionMenu";
import { Tabs } from "@/components/ui/Tabs";
import { useConfirm } from "@shop/ui/confirm";
import { Button } from "@shop/ui/admin-button";
import { toast } from "@shop/ui/toast";
import { suppliesApi } from "../../api";
import { stepText } from "../../model/format";
import { commonAsks, waitingCounts, type Pair } from "../../model/ledger";
import { useDesk } from "../../queries/desk";
import { useStage } from "../../queries/receiving";
import { useUrlChoice } from "../../queries/use-url-param";
import { ActionBar } from "../common/ActionBar";
import { STUCK_ID, StuckEdits } from "../common/StuckEdits";
import { SupplyHeader } from "../common/SupplyHeader";
import { AddLineSheet, AddPicturesSheet } from "../documents/AddSheets";
import { DocumentsPanel } from "../documents/DocumentsPanel";
import { OriginalViewer, type OriginalAt } from "../documents/OriginalViewer";
import { ReadingNotes } from "../documents/ReadingNotes";
import type { PairActions } from "../ledger/pair-actions";
import { PairLedger } from "../ledger/PairLedger";
import { orderItems } from "../order/OrderMenu";
import { OrderNotes } from "../order/OrderNotes";
import { OrderSheets, type OrderSheet } from "../order/OrderSheets";
import { CardSheet } from "./CardSheet";
import { MoneyPanel } from "./MoneyPanel";
import { ProductSheet } from "./ProductSheet";
import { QuestionSheet } from "./QuestionSheet";
import { ReviewSummary } from "./ReviewSummary";

const TABS = ["all", "asks", "docs", "money"] as const;
type Tab = (typeof TABS)[number];

type Sheet = { kind: "ask"; id: string | null } | { kind: "pick"; line: string } | { kind: "card"; key: string } | { kind: "pictures" } | { kind: "line"; documentId: string | null };

export function ReviewStep() {
  const { view, pairs, editable } = useDesk();
  const [tab, setTab] = useUrlChoice<Tab>("tab", TABS);
  const [sheet, setSheet] = useState<Sheet | null>(null);
  const [order, setOrder] = useState<OrderSheet | null>(null);
  // Оригинал открывается поверх вопроса и закрывается обратно к нему.
  const [original, setOriginal] = useState<OriginalAt | null>(null);

  const actions = useMemo<PairActions>(
    () => ({
      onAsk: (id) => setSheet({ kind: "ask", id }),
      onPick: (p) => setSheet({ kind: "pick", line: p.position.id }),
      onCard: (p) => p.fresh && setSheet({ kind: "card", key: p.fresh.key }),
      onOriginal: (p) => {
        const place = p.position.places[0];
        if (place) setOriginal(place);
      },
      onStep: (step, p) => setOrder({ step, line: p.position.id }),
    }),
    [],
  );
  const documents = { onOriginal: setOriginal, onAddPictures: () => setSheet({ kind: "pictures" }), onAddLine: (documentId: string | null) => setSheet({ kind: "line", documentId }) };

  return (
    <>
      <SupplyHeader actions={<Menu onPictures={documents.onAddPictures} onLine={() => documents.onAddLine(null)} onOrder={setOrder} />} />
      <StuckEdits />
      <ReadingNotes />
      <ReviewSummary />
      <OrderNotes />
      <Tabs
        className="mb-3"
        value={tab}
        onChange={setTab}
        items={[
          { value: "all", label: "Все", count: pairs.filter((p) => p.state !== "off").length },
          { value: "asks", label: "Вопросы", count: view.questions.length },
          { value: "docs", label: "Документы", count: view.orders.reduce((n, o) => n + o.pictures.length, 0) },
          { value: "money", label: "Деньги" },
        ]}
      />
      {tab === "docs" && <DocumentsPanel actions={documents} />}
      {tab === "money" && <MoneyPanel />}
      {(tab === "all" || tab === "asks") && <Lines pairs={pairs} onlyAsks={tab === "asks"} actions={actions} onAll={() => setTab("all")} />}
      {editable && <Next onSheet={setSheet} onTab={setTab} />}

      <Sheets sheet={sheet} onClose={() => setSheet(null)} onOriginal={setOriginal} />
      <OrderSheets sheet={order} onOpen={setOrder} onClose={() => setOrder(null)} />
      {original && <OriginalViewer at={original} onClose={() => setOriginal(null)} />}
    </>
  );
}

function Sheets({ sheet, onClose, onOriginal }: { sheet: Sheet | null; onClose(): void; onOriginal(at: OriginalAt): void }) {
  const { view, pairs } = useDesk();
  const picked = sheet?.kind === "pick" ? (pairs.find((p) => p.position.id === sheet.line) ?? null) : null;
  // Карточка исчезает сама, когда её строки выбрали товар магазина.
  const card = sheet?.kind === "card" ? (view.cards.find((c) => c.key === sheet.key) ?? null) : null;
  return (
    <>
      {sheet?.kind === "ask" && <QuestionSheet opened={sheet.id} onClose={onClose} onOriginal={onOriginal} />}
      <ProductSheet pair={picked} onClose={onClose} />
      {card && <CardSheet card={card} onClose={onClose} />}
      {sheet?.kind === "pictures" && <AddPicturesSheet onClose={onClose} />}
      {sheet?.kind === "line" && <AddLineSheet documentId={sheet.documentId} onClose={onClose} />}
    </>
  );
}

function Lines({ pairs, onlyAsks, actions, onAll }: { pairs: Pair[]; onlyAsks: boolean; actions: PairActions; onAll: () => void }) {
  const { view, editable } = useDesk();
  const common = commonAsks(view, pairs);
  if (onlyAsks && common.length === 0 && pairs.every((p) => p.state !== "asked")) {
    return (
      <div className="panel flex flex-col items-start gap-3 p-4 text-[14px]">
        <b>Вопросов нет</b>
        <Button onClick={onAll}>Показать все позиции</Button>
      </div>
    );
  }
  return (
    <div className="flex flex-col gap-2.5">
      {common.map((q) => (
        <button key={q.id} type="button" disabled={!editable || q.hidden} onClick={() => actions.onAsk(q.id)} className="focusable panel flex min-h-14 w-full items-center justify-between gap-3 p-4 text-left enabled:hover:bg-[var(--surface-hover)]">
          <span className="min-w-0">
            <b className="block text-[14px] leading-snug">{q.hidden ? "Вопрос о закупочных ценах" : q.prompt}</b>
            <span className="text-[13px] text-[#F6B84B]">{q.hidden ? "Ответит админ с правом «Финансы»" : q.reason}</span>
          </span>
          {editable && !q.hidden && <span className="shrink-0 text-[13px] font-semibold text-[var(--accent-hi)]">Ответить</span>}
        </button>
      ))}
      <PairLedger pairs={onlyAsks ? pairs.filter((p) => p.state === "asked") : pairs} actions={actions} onlyTodo={onlyAsks} />
    </div>
  );
}

/** Большая кнопка: шаг выбирает сервер, экран только ведёт к нему. */
function Next({ onSheet, onTab }: { onSheet(s: Sheet): void; onTab(t: Tab): void }) {
  const desk = useDesk();
  const { view, pairs, save, lane } = desk;
  const [, setStage] = useStage();
  const n = waitingCounts(view, pairs);
  const stuck = lane.queue.some((e) => e.state === "conflict" || e.state === "failed");
  if (stuck) {
    return <ActionBar action="Показать правки" note="Есть правки, которые не сохранились" onAction={() => document.getElementById(STUCK_ID)?.scrollIntoView({ block: "center" })} />;
  }
  const step = view.nextAction;
  // Две карточки с одним названием сервер не создаст, поэтому сначала ведём к названию.
  const twin = step === "FIX" ? view.cards.find((c) => c.sameTitle) : undefined;
  if (twin) {
    return <ActionBar action="Уточнить название" note="Так уже называется другая карточка" onAction={() => onSheet({ kind: "card", key: twin.key })} />;
  }
  const text = stepText(step, n);
  const show = (state: Pair["state"]) => {
    onTab("all");
    const target = pairs.find((p) => p.state === state);
    // Вкладка перерисуется, и только тогда строка появится на странице.
    if (target) window.requestAnimationFrame(() => document.getElementById(`pair-${target.position.id}`)?.scrollIntoView({ block: "center" }));
  };
  const fix = async () => {
    const done = await desk.act("fix", { startBox: n.onHand }, (head) => suppliesApi.fix(view.id, n.onHand, head));
    if (done?.warnings.includes("CATALOG_CHANGED")) toast.info("Пока вы сверяли, в магазине что-то изменилось. Посмотрите ещё раз");
    else if (done) {
      toast.info("Заказ зафиксирован");
      onTab("all");
      if (n.onHand) setStage("count");
    }
  };
  const go = () => {
    switch (step) {
      case "ANSWER":
        return onSheet({ kind: "ask", id: null });
      case "LOOK":
        return show("look");
      case "CHOOSE_PRODUCT": {
        const first = pairs.find((p) => p.state === "choose");
        return first && onSheet({ kind: "pick", line: first.position.id });
      }
      case "SET_RATE":
      case "CHECK_MONEY":
        return onTab("money");
      case "FINISH_DEFERRED":
        return void desk.act("again", undefined, (head) => suppliesApi.askAgain(view.id, head), true);
      case "ADD_GOODS":
        return onTab("docs");
      case "FIX":
        return void fix();
      default:
        return undefined;
    }
  };
  const theirs = financeOnly(step, desk);
  const busy = lane.acting !== null || desk.settling;
  return <ActionBar action={text.action} note={theirs ?? text.note} loading={busy} disabled={theirs !== null || step === "WAIT_READING" || (step === "FIX" && save !== "saved")} onAction={go} />;
}

/** Дальше может только админ с «Финансами»: кнопка объясняет это, а не ведёт в тупик. */
function financeOnly(step: string, { view, pairs }: ReturnType<typeof useDesk>): string | null {
  if (view.finance) return null;
  const stopped = "Остальное готово. Закупочные цены сверит админ с правом «Финансы»";
  if (step === "SET_RATE" || step === "CHECK_MONEY") return stopped;
  if (step === "ANSWER") return view.questions.every((q) => q.hidden) ? stopped : null;
  if (step === "LOOK") return pairs.some((p) => p.state === "look") ? null : stopped;
  return null;
}

function Menu({ onPictures, onLine, onOrder }: { onPictures: () => void; onLine: () => void; onOrder: (sheet: OrderSheet) => void }) {
  const desk = useDesk();
  const confirm = useConfirm();
  const { view, editable } = desk;
  const bin = (action: "DELETE" | "RESTORE") => desk.act("bin", { action }, (head) => suppliesApi.bin(view.id, action, head), action === "RESTORE");
  const remove = async () => {
    const ok = await confirm({ title: "Удалить поставку?", message: "Остатки не изменятся. Вернуть её можно в течение 30 дней.", confirmLabel: "Удалить", danger: true });
    if (ok && (await bin("DELETE"))) toast.info("Поставка удалена. Её можно восстановить");
  };
  if (view.deleted) {
    return view.mayEdit ? (
      <Button icon={<Undo2 className="h-4 w-4" />} loading={desk.lane.acting !== null} onClick={() => void bin("RESTORE")}>
        Восстановить
      </Button>
    ) : null;
  }
  if (!editable) return null;
  const items: MenuItem[] = [
    { key: "pictures", label: "Добавить скрины", icon: <ImagePlus className="h-4 w-4" />, onSelect: onPictures },
    { key: "line", label: "Вписать товар", icon: <PencilLine className="h-4 w-4" />, onSelect: onLine },
    ...orderItems(view, onOrder),
    { key: "delete", label: "Удалить поставку", icon: <Trash2 className="h-4 w-4" />, danger: true, onSelect: () => void remove() },
  ];
  return <ActionMenu title={`Поставка №${view.id}`} items={items} trigger="header" label="Действия с поставкой" />;
}
