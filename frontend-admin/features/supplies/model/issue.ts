/** Отложенная вещь: какие решения для неё возможны и что для каждого нужно сказать. */
import type { Schemas } from "@shop/core/api/schemas";
import { toMinor } from "@shop/core/money";
import { UNKNOWN } from "./count";
import { units } from "./format";
import { waitingOf } from "./shipment";
import type { SupplyDecision, SupplyPosition, SupplyPutAside, SupplyView } from "./types";
import { cleanValue } from "./value";

export type SupplyResolution = Schemas["SupplyResolution"];
export type IssueAction = Exclude<SupplyDecision["action"], "COUNTED">;

/** Товар магазина, о котором идёт речь: сам отложенный или найденный вместо неизвестного. */
export interface IssueGoods {
  value: string;
  title: string;
  variant: string | null;
  picture: string | null;
}

export interface IssueWay {
  /** PICK — сначала сказать, что это за товар. */
  action: IssueAction | "PICK";
  title: string;
  note: string;
}

const orderLines = (view: SupplyView) => view.orders.flatMap((o) => o.positions).filter((p) => p.card !== null && waitingOf(p) > 0);

export const goodsOfItem = (item: SupplyPutAside): IssueGoods | null =>
  item.goods.startsWith(UNKNOWN) ? null : { value: item.goods, title: item.title ?? "Товар удалён из каталога", variant: item.variant, picture: item.picture };

/** Строки заказа, которые эта вещь может закрыть вместо заказанного. */
export const replaceable = (view: SupplyView, goods: IssueGoods): SupplyPosition[] => orderLines(view).filter((p) => p.card?.value !== goods.value);

const stillWaited = (view: SupplyView, goods: IssueGoods) =>
  orderLines(view)
    .filter((p) => p.card?.value === goods.value)
    .reduce((n, p) => n + waitingOf(p), 0);

/** Решения, которые сервер примет; ни одно не подсказано. */
export function waysOf(view: SupplyView, item: SupplyPutAside, goods: IssueGoods | null): IssueWay[] {
  const out: IssueWay[] = [];
  const waited = goods ? stillWaited(view, goods) : 0;
  const others = goods ? replaceable(view, goods).length > 0 : orderLines(view).length > 0;
  if (!goods) out.push({ action: "PICK", title: "Это товар из магазина", note: "Найти его и решить, что с ним делать" });
  if (waited > 0) out.push({ action: "ORDERED", title: "Это заказанный товар", note: `По заказу ждём ещё ${units(waited)}` });
  if (goods && item.left > 0) {
    if (others) out.push({ action: "REPLACEMENT", title: "Оставляем замену", note: "Приехало вместо другого товара из заказа" });
    if (view.finance) {
      out.push({ action: "PAID", title: "Докупили отдельно", note: "Есть своя закупочная цена" });
      out.push({ action: "SAMPLE", title: "Подарок или образец", note: "Поставщик положил бесплатно" });
    }
  }
  if (others) out.push({ action: "WAIT_RIGHT", title: "Поставщик дошлёт правильный", note: "Заказанный ждём дальше, этот на склад не попадёт" });
  out.push({ action: "RETURN", title: "Возвращаем поставщику", note: "На склад не попадёт" });
  out.push({ action: "ELSEWHERE", title: "Из другой поставки", note: "Здесь не учитываем: примите его в той поставке" });
  return out;
}

export interface IssueDraft {
  action: IssueAction;
  goods: IssueGoods | null;
  line: SupplyPosition | null;
  whole: number;
  damaged: number;
  /** Закупка за штуку у докупленного, доплата за всё — у замены. */
  money: string;
  note: string;
}

/** Встаёт ли вещь на склад: тогда нужен расчёт и цена продажи. */
export const shelves = (action: IssueAction) => action === "ORDERED" || action === "REPLACEMENT" || action === "PAID" || action === "SAMPLE";

export function limitsOf(view: SupplyView, item: SupplyPutAside, d: Pick<IssueDraft, "action" | "goods" | "line">): { whole: number; damaged: number; all: number } {
  const both = item.left + item.leftDamaged;
  switch (d.action) {
    case "ORDERED":
      return { whole: item.left, damaged: item.leftDamaged, all: d.goods ? Math.min(both, stillWaited(view, d.goods)) : 0 };
    case "REPLACEMENT":
      return { whole: item.left, damaged: 0, all: d.line ? Math.min(item.left, waitingOf(d.line)) : 0 };
    case "PAID":
    case "SAMPLE":
      return { whole: item.left, damaged: 0, all: item.left };
    default:
      return { whole: item.left, damaged: item.leftDamaged, all: both };
  }
}

/** Берём всё, что можно: остаток человек уменьшит сам, если решений несколько. */
export function draftOf(view: SupplyView, item: SupplyPutAside, action: IssueAction, goods: IssueGoods | null, line: SupplyPosition | null): IssueDraft {
  const most = limitsOf(view, item, { action, goods, line });
  const whole = Math.min(most.whole, most.all);
  return { action, goods, line, whole, damaged: Math.min(most.damaged, most.all - whole), money: "", note: "" };
}

const MONEY_MAX = 10_000_000_000;

function minorOf(text: string): number | null {
  const clean = cleanValue("money", text);
  if (!clean) return null;
  const minor = toMinor(clean);
  return minor > 0 && minor <= MONEY_MAX ? minor : null;
}

/** Чего ещё не хватает; `null` — можно продолжать. */
export function missingIn(d: IssueDraft): string | null {
  if (d.whole + d.damaged === 0) return "Укажите количество";
  if (d.action === "PAID" && minorOf(d.money) === null) return "Впишите закупку за штуку";
  if (d.action === "REPLACEMENT" && d.money.trim() !== "" && minorOf(d.money) === null) return "Проверьте сумму доплаты";
  if (needsNote(d) && d.note.trim() === "") return NOTE_ASK[d.action] ?? "Напишите пояснение";
  return null;
}
const needsNote = (d: IssueDraft) => d.action === "PAID" || d.action === "SAMPLE" || (d.action === "REPLACEMENT" && d.money.trim() !== "");
const NOTE_ASK: Partial<Record<IssueAction, string>> = {
  PAID: "Напишите, откуда известна цена",
  SAMPLE: "Напишите, почему бесплатно",
  REPLACEMENT: "Напишите, откуда известна доплата",
};

/** Есть ли что спросить, кроме самого решения. */
export const asksTerms = (d: IssueDraft, item: SupplyPutAside) => !shelves(d.action) || d.action === "PAID" || d.action === "SAMPLE" || item.left + item.leftDamaged > 1;

export function resolutionOf(box: string, item: SupplyPutAside, d: IssueDraft): SupplyResolution {
  const minor = minorOf(d.money) ?? undefined;
  return {
    box: Number(box),
    item: item.id,
    action: d.action,
    qty: d.whole + d.damaged,
    damaged: d.damaged,
    goods: item.goods.startsWith(UNKNOWN) && shelves(d.action) ? d.goods?.value : undefined,
    lineId: d.line ? Number(d.line.id) : undefined,
    unitMinor: d.action === "PAID" ? minor : undefined,
    extraMinor: d.action === "REPLACEMENT" ? minor : undefined,
    note: d.note.trim() || undefined,
  };
}

const DECIDED: Record<SupplyDecision["action"], string> = {
  COUNTED: "Пересчитали",
  ORDERED: "Зачислили по заказу",
  REPLACEMENT: "Оставили вместо заказанного",
  PAID: "Докупили отдельно",
  SAMPLE: "Подарок или образец",
  WAIT_RIGHT: "Поставщик дошлёт правильный",
  RETURN: "Возвращаем поставщику",
  ELSEWHERE: "Из другой поставки",
};
export const decisionText = (d: SupplyDecision) => `${DECIDED[d.action]} · ${units(d.qty)}${d.damaged > 0 ? `, брак ${d.damaged}` : ""}`;
