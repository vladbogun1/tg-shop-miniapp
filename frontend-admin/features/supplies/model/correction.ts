/** «Исправить» принятое: что можно поправить у строки, что для этого спросить и какими словами показать итог. */
import type { ApiError } from "@shop/core/errors";
import { amount, currencySign, plural, typedNumber, units } from "./format";
import type { Pair } from "./ledger";
import type { SupplyCorrection, SupplyCorrectionKind, SupplyCorrectionPreview, SupplyView } from "./types";

export type CorrectionKind = SupplyCorrectionKind | "SUPPLY";

export interface CorrectionWay {
  kind: CorrectionKind;
  title: string;
  note: string;
}

/** Товары приехали или заказ хотя бы зафиксирован; поставку из старого раздела правят только после прихода. */
const correctable = (view: SupplyView, pair: Pair) =>
  pair.position.state === "ACTIVE" && !view.deleted && (view.phase === "PARTIAL" || view.phase === "RECEIVED" || (view.phase === "FIXED" && pair.order.state !== "LEGACY"));

/** Что сервер примет от этого админа; пусто — исправлять нечего. */
export function correctionWays(view: SupplyView, pair: Pair): CorrectionWay[] {
  if (!correctable(view, pair)) return [];
  const came = pair.position.received > 0;
  const currency = pair.order.money?.currency;
  const out: CorrectionWay[] = [];
  if (came && pair.position.card) out.push({ kind: "GOODS", title: "Не тот товар", note: "Например, выбрали другой цвет" });
  if (view.finance) out.push({ kind: "PRICE", title: "Не та закупка", note: "Пересчитаем и то, что уже продано" });
  if (came) out.push({ kind: "QTY", title: "Не то количество", note: "Приехало больше или меньше" });
  if (view.finance && currency && currency !== "UAH") out.push({ kind: "RATE", title: "Не тот курс", note: "Пересчитаем весь заказ, а не только этот товар" });
  if (came && view.finance && view.phase !== "FIXED") out.push({ kind: "SUPPLY", title: "Строка из другой поставки", note: "Перенести вместе с закупкой" });
  return out;
}

/** Частые причины: одно нажатие вместо набора. */
export const CORRECTION_REASONS: Record<CorrectionKind, readonly string[]> = {
  GOODS: ["Выбрали не тот цвет", "Перепутали похожие товары"],
  PRICE: ["Ошиблись при сверке", "Продавец изменил цену"],
  QTY: ["Ошиблись при пересчёте", "Нашли ещё в коробке"],
  RATE: ["Указали не тот курс"],
  SUPPLY: ["Строка попала не в ту поставку"],
};

/** Сколько штука стоит сейчас, в валюте, в которой поставка хранит закупку; null — показать нечего. */
export function unitNow(pair: Pair, currency: string): number | null {
  const { price, qty } = pair.position;
  if (!price || !qty) return null;
  const sum = currency === "UAH" ? price.netUahMinor : pair.order.money?.currency === currency ? price.netMinor : null;
  return sum === null ? null : Math.round(sum / qty);
}

/** Команда без причины и цены продажи: их сервер ждёт только при записи, расчёт от них не зависит. */
export type CorrectionCommand = Omit<SupplyCorrection, "reason" | "price">;

export type SoldAnswers = Readonly<Record<string, boolean>>;

/** Перенос строки в другую поставку: у сервера это отдельная команда, для человека — такое же исправление. */
export interface Reassigning {
  kind: "SUPPLY";
  lineId: string;
  targetId: string;
}

export type Correcting = CorrectionCommand | Reassigning;

export const isReassigning = (asked: Correcting): asked is Reassigning => asked.kind === "SUPPLY";

/** Ответы «что получил покупатель» добавляются к уже данным: сервер может спросить про заказы не за один раз. */
export function withSold(asked: CorrectionCommand, sold: SoldAnswers): CorrectionCommand {
  const known = Object.fromEntries((asked.sales ?? []).map((s) => [s.orderId ?? "", s.corrected ?? false]));
  return { ...asked, sales: Object.entries({ ...known, ...sold }).map(([orderId, corrected]) => ({ orderId, corrected })) };
}

export function changeText(kind: CorrectionKind, value: string | null, currency: string | null): string {
  if (value === null) return "неизвестно";
  if (kind === "PRICE") return amount(Number(value), currency ?? "UAH");
  if (kind === "RATE") return typedNumber(value);
  if (kind === "QTY") return units(Number(value));
  return kind === "SUPPLY" ? `№${value}` : value;
}

const WARNING: Record<string, string> = {
  PRICE_BELOW_PURCHASE: "Цена продажи ниже закупки",
  QUEUE_GETS: "Товар достанется покупателям из очереди, им придёт сообщение",
  ORDERS_NAME_OTHER_GOODS: "Проданные останутся в заказах под прежним названием",
  SHOWN: "Карточка появится на сайте",
  LINE_SHRINKS: "Заказанное количество станет меньше",
  LINE_GROWS: "Заказанное количество станет больше, закупка вырастет",
  CLOSED_CAME: "Засчитаем то, что раньше решили не ждать",
  EXPECTED_AGAIN: "Недостающие снова будем ждать",
  PARTS_ELSEWHERE: "Часть этой строки лежит в другой поставке, там курс не изменится",
  EXPENSES_STAY: "Расходы останутся в прежней поставке",
  PREORDER_OFF: "Предзаказ в прежней поставке выключится",
};

export const correctionWarnings = (codes: readonly string[]) => codes.flatMap((c) => WARNING[c] ?? []);

/** Последствия, о которых надо сказать одной строкой; товары и заказы идут списками. */
export function touched(preview: SupplyCorrectionPreview): string | null {
  const out = [preview.sold > 0 && `продано ${units(preview.sold)}`, preview.reserved > 0 && `в неоплаченных заказах ${units(preview.reserved)}`].filter(Boolean);
  return out.length > 0 ? `Из поставки ${out.join(", ")}`.replace(/\.$/, "") : null;
}

export interface Refusal {
  text: string;
  /** Сколько можно, чтобы получилось; null — подсказать нечего. */
  possible: number | null;
  /** Заказы, про которые надо сказать, что получил покупатель. */
  orders: string[];
}

const plain = (text: string): Refusal => ({ text, possible: null, orders: [] });

function fewer(held: boolean, least: number): Refusal {
  const why = held ? "Остальные отложены для покупателей" : "Остальные уже проданы или списаны";
  return { text: `Меньше ${units(least)} поставить нельзя. ${why}`, possible: least, orders: [] };
}

function replaced(held: boolean, left: number): Refusal {
  if (left > 0) return { text: `Заменить можно только ${units(left)}: ${held ? "остальные отложены для покупателей" : "остальных на полке уже нет"}`, possible: left, orders: [] };
  return plain(held ? "Все эти товары отложены для покупателей" : "Заменять нечего: все полученные уже проданы. Если отправили другой товар, исправьте его в самом заказе");
}

const ordersOf = (e: ApiError) => (Array.isArray(e.details.orders) ? e.details.orders.filter((o): o is string => typeof o === "string") : []);

/** Те же границы, что и при сверке нового заказа. */
const JUMP = 3;

/** Закупка или курс меняются в разы: чаще всего это опечатка или число в другой валюте. */
export function jump(kind: CorrectionKind, preview: Pick<SupplyCorrectionPreview, "was" | "became">, currency: string | null): string | null {
  const was = Number(preview.was);
  const became = Number(preview.became);
  if ((kind !== "PRICE" && kind !== "RATE") || !(was > 0) || !(became > 0)) return null;
  const times = became > was ? became / was : was / became;
  if (times < JUMP) return null;
  const sign = kind === "PRICE" ? `. Сумма указана в ${currencySign(currency ?? "UAH")}` : "";
  return `${kind === "PRICE" ? "Закупка" : "Курс"} станет ${became > was ? "больше" : "меньше"} в ${Math.round(times)} ${plural(Math.round(times), "раз", "раза", "раз")}${sign}. Проверьте, нет ли опечатки`;
}

/** Сколько стоит строка и не поправили ли её после фиксации: «1 × 6,79» рядом с «7,10» без пояснения выглядит ошибкой. */
export function paidFor({ position: p, order }: Pair): { text: string; corrected: boolean } | null {
  const { price } = p;
  if (!price) return null;
  const currency = order.money?.currency ?? undefined;
  // Закупку исправили сразу в гривне: в валюте заказа её больше нет.
  if (price.netMinor === null) return price.netUahMinor === null || price.unitMinor === null ? null : { text: amount(price.netUahMinor, "UAH"), corrected: true };
  const qty = p.qty ?? 0;
  const printed = price.unitMinor === null ? price.netMinor : price.unitMinor * qty - price.discountMinor;
  const fixed = order.state === "FIXED" || order.state === "LEGACY";
  return { text: amount(price.netMinor, currency), corrected: fixed && Math.abs(price.netMinor - printed) > Math.max(1, qty) };
}

const MODEL = /\d/;

/** С чего искать правильный товар: перепутанный обычно отличается концом названия — цветом. */
export function likeTitle(title: string): string {
  const words = title.trim().split(/\s+/);
  const last = words.reduce((at, w, i) => (MODEL.test(w) ? i : at), -1);
  const keep = last > 0 && last < words.length - 1 ? last + 1 : Math.max(1, words.length - 1);
  return words.slice(0, keep).join(" ");
}

/** Отказ склада словами с числом: «меньше нельзя» без числа заставляет подбирать. */
export function refusalOf(e: ApiError, kind: CorrectionKind, received: number, finance: boolean): Refusal {
  if (kind === "SUPPLY" && e.code === "HAS_DEPENDENCIES") return plain("На эту строку записан отдельный расход. Сначала распределите его иначе во вкладке «Деньги»");
  const { left } = e.details;
  if (typeof left !== "number") return plain(e.message);
  const held = e.code === "HOLD_CONFLICT";
  if (kind === "QTY") return fewer(held, received - left);
  if (kind !== "GOODS") return plain(e.message);
  const orders = finance && e.code === "SALE_PROOF_REQUIRED" ? ordersOf(e) : [];
  return orders.length > 0 ? { text: "Часть уже в заказах. Что на самом деле получил покупатель?", possible: left > 0 ? left : null, orders } : replaced(held, left);
}
