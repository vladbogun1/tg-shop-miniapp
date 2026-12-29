/**
 * Что можно сделать с заказом целиком и с его строкой: перенести, объединить, разделить, перестать ждать. Последнее
 * слово за сервером; здесь — чтобы недоступное было видно заранее и сразу с причиной.
 */
import { formatDayMonth } from "@shop/core/time";
import { positions, units } from "./format";
import type { Pair } from "./ledger";
import { waitingOf } from "./shipment";
import type { SupplyCard, SupplyPosition, SupplyPreorderTerms, SupplyShipment, SupplyView } from "./types";

export type OrderStep = "TERM" | "PREORDER" | "MOVE" | "MERGE" | "REOPEN" | "COPY" | "CANCEL";
export type LineStep = "SPLIT" | "JOIN" | "MOVE" | "TAKE_BACK" | "CANCEL";

export interface OrderMove {
  step: OrderStep;
  label: string;
  /** Почему сейчас нельзя; null — можно. */
  refused: string | null;
}

const COUNTING = "Сначала закончите пересчёт коробки";
const LEGACY = "Поставка заведена в старом разделе";
const CAME = "Товар уже приходил";

const drafted = (view: SupplyView) => view.phase === "REVIEW" || view.phase === "READING";
const expected = (view: SupplyView) => view.phase === "FIXED" || view.phase === "PARTIAL";
const lines = (view: SupplyView) => view.orders.flatMap((o) => o.positions).filter((p) => p.state === "ACTIVE");
/** К строке ещё ничего не пришло, и её не закрывали. */
const whole = (p: SupplyPosition) => p.received + p.replaced + p.closed === 0;
const legacyPlan = (view: SupplyView) => view.phase === "FIXED" && view.orders.some((o) => o.state === "LEGACY");
const counting = (view: SupplyView) => view.boxes.some((b) => b.state === "COUNTING");

/** Перенести или разделить нельзя, пока считают коробку и пока поставка живёт по старым правилам. */
const stuck = (view: SupplyView): string | null => (counting(view) ? COUNTING : legacyPlan(view) ? LEGACY : null);

/** Строки, которые можно забрать в другую поставку: в черновике — только целыми заказами. */
export const movable = (view: SupplyView) => (expected(view) ? lines(view).filter(whole) : []);
/** Заказы черновика, в которых есть что переносить. */
export const movableOrders = (view: SupplyView) => (drafted(view) ? view.orders.filter((o) => o.positions.length > 0) : []);

function moveRefused(view: SupplyView): string | null {
  if (drafted(view)) return movableOrders(view).length > 1 ? null : "В поставке один заказ. Её можно только объединить с другой";
  if (movable(view).length === 0) return "Ко всем строкам уже что-то пришло";
  return leavesNothing(view, 1) ? "В поставке одна строка. Её можно только объединить с другой" : null;
}

/** После переноса в зафиксированной поставке должно остаться чего ждать. */
export const leavesNothing = (view: SupplyView, moved: number) => view.phase === "FIXED" && moved >= lines(view).filter((p) => waitingOf(p) > 0).length;

const move = (step: OrderStep, label: string, refused: string | null = null): OrderMove => ({ step, label, refused });

export function orderMoves(view: SupplyView): OrderMove[] {
  if (view.deleted || view.phase === "MERGED") return [];
  const copy = view.phase !== "READING" && lines(view).length > 0 ? [move("COPY", "Создать копию")] : [];
  if (!expected(view) && !drafted(view)) return copy;
  const terms = expected(view) ? [move("TERM", "Срок и перевозка"), move("PREORDER", "Предзаказ")] : [];
  const own = view.mayEdit ? changes(view) : [];
  // Отмена — последней, подальше от остального.
  return [...terms, ...own.filter((m) => m.step !== "CANCEL"), ...copy, ...own.filter((m) => m.step === "CANCEL")];
}

/** Состав заказа меняет тот, кто его завёл, или «Финансы». */
function changes(view: SupplyView): OrderMove[] {
  const came = lines(view).some((p) => !whole(p));
  const untouched = stuck(view) ?? (came ? CAME : null);
  const moves = [move("MOVE", drafted(view) ? "Перенести заказ" : "Перенести строки", stuck(view) ?? moveRefused(view))];
  if (view.finance && view.phase !== "PARTIAL") moves.push(move("MERGE", "Объединить с другой поставкой", untouched));
  if (view.phase === "FIXED") moves.push(move("REOPEN", "Вернуть в сверку", untouched));
  if (expected(view) && lines(view).some((p) => waitingOf(p) > 0)) moves.push(move("CANCEL", came ? "Остальное не приедет" : "Отменить поставку", counting(view) ? COUNTING : null));
  return moves;
}

const part = (p: SupplyPosition) => p.key.includes("/") && p.cameFrom === null;

/** Что можно сделать с одной строкой. Недоступного не показываем: меню строки и так короткое. */
export function lineSteps(view: SupplyView, { position: p }: Pair): LineStep[] {
  if (view.deleted || !view.mayEdit || p.state !== "ACTIVE" || counting(view)) return [];
  if (drafted(view)) return part(p) ? ["JOIN"] : several(p) ? ["SPLIT"] : [];
  if (!expected(view)) return [];
  const free = !legacyPlan(view) && whole(p) ? freeSteps(view, p) : [];
  return waitingOf(p) > 0 ? [...free, "CANCEL"] : free;
}

const several = (p: SupplyPosition) => (p.qty ?? 0) > 1;

/** Строку, к которой ничего не пришло, можно двигать целиком. */
function freeSteps(view: SupplyView, p: SupplyPosition): LineStep[] {
  const steps: (LineStep | false)[] = [several(p) && "SPLIT", part(p) && "JOIN", p.cameFrom !== null && "TAKE_BACK", !leavesNothing(view, 1) && "MOVE"];
  return steps.filter((s) => s !== false);
}

/** Подходит ли поставка, чтобы принять строки или войти в эту: та же стадия, и на склад ещё ничего не пришло. */
export function fitsWith(view: SupplyView, other: SupplyCard): boolean {
  if (other.id === view.id || other.deleted) return false;
  return drafted(view) ? other.phase === "REVIEW" : other.phase === "FIXED" && other.sums.received === 0;
}

/** Части строки: первая — то, что останется, остальные отделяет человек. */
export function partsOf(qty: number, cut: readonly number[]): number[] | null {
  const rest = qty - cut.reduce((n, c) => n + c, 0);
  return cut.length > 0 && rest > 0 && cut.every((c) => c > 0) ? [rest, ...cut] : null;
}

export interface Moved {
  supply: string;
  lines: string[];
  text: string;
}

/** Куда ушли строки этой поставки и откуда пришли чужие, по поставкам. */
export function movedLines(view: SupplyView): { away: Moved[]; here: Moved[] } {
  const all = view.orders.flatMap((o) => o.positions);
  const by = (which: "wentTo" | "cameFrom", own: readonly SupplyPosition[]): Moved[] => {
    const groups = new Map<string, SupplyPosition[]>();
    for (const p of own) {
      const supply = p[which];
      if (supply !== null) groups.set(supply, [...(groups.get(supply) ?? []), p]);
    }
    return [...groups].map(([supply, ps]) => ({ supply, lines: ps.map((p) => p.id), text: `${positions(ps.length)}, ${units(ps.reduce((n, p) => n + (p.qty ?? 0), 0))}` }));
  };
  return { away: by("wentTo", all.filter((p) => p.state === "SPLIT")), here: by("cameFrom", all.filter((p) => p.state === "ACTIVE")) };
}

export function preorderText(terms: SupplyPreorderTerms): string {
  if (!terms.enabled) return "Выключен";
  return terms.distribution === "ALL_AT_ONCE" ? "Включён · сообщим всем сразу" : `Включён · бронь на ${terms.holdHours}\u00a0ч`;
}

/** Срок так, как его увидят покупатели. */
export function termText(s: SupplyShipment | null): string {
  const from = s?.from ? formatDayMonth(s.from) : "";
  const to = s?.to ? formatDayMonth(s.to) : "";
  switch (s?.eta) {
    case "DATE":
      return from;
    case "RANGE":
      return `${from} – ${to}`;
    case "APPROX":
      return `Примерно ${to || from}`;
    default:
      return "Срок не указан";
  }
}

export type ShipmentDraft = Record<"eta" | "from" | "to" | "way" | "carrier" | "tracking", string>;

export function shipmentDraft(s: SupplyShipment | null): ShipmentDraft {
  return { eta: s?.eta ?? "HIDDEN", from: s?.from ?? "", to: s?.to ?? "", way: s?.way ?? "", carrier: s?.carrier ?? "", tracking: s?.tracking ?? "" };
}

/** Чего не хватает, чтобы записать срок; null — всё на месте. */
export function termMissing(d: ShipmentDraft): string | null {
  if (d.eta === "DATE" && !d.from) return "Укажите день";
  if (d.eta === "APPROX" && !d.to) return "Укажите примерный день";
  if (d.eta === "RANGE" && (!d.from || !d.to)) return "Укажите оба дня";
  return d.eta === "RANGE" && d.to < d.from ? "Второй день раньше первого" : null;
}

/** Пустое поле для сервера — `null`; лишние для выбранного вида срока дни не отправляем. */
export function shipmentOf(d: ShipmentDraft): SupplyShipment {
  const text = (s: string) => s.trim() || null;
  return {
    eta: d.eta as NonNullable<SupplyShipment["eta"]>,
    from: d.eta === "DATE" || d.eta === "RANGE" ? text(d.from) : null,
    to: d.eta === "APPROX" || d.eta === "RANGE" ? text(d.to) : null,
    way: (text(d.way) as SupplyShipment["way"]) ?? null,
    carrier: text(d.carrier),
    tracking: text(d.tracking),
  };
}
