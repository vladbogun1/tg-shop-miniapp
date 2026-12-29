/**
 * Ведомость сверки: слева строка заказа, справа товар магазина. Здесь решается, в каком состоянии пара и что с ней
 * делать дальше; сами проверки сделал сервер.
 */
import { FEATURE_LABEL } from "./format";
import type { SupplyAsk, SupplyNewCard, SupplyOrder, SupplyPosition, SupplyProofs, SupplyShopCard, SupplyView } from "./types";

/**
 * asked — есть вопрос; aside — ответ отложили; choose — товар не выбран; look — числа совпали в обоих чтениях, но их
 * должен увидеть человек; finance — то же про цену, а права «Финансы» нет; fresh — новый товар; same — всё сошлось;
 * off — строка не входит в заказ.
 */
export type PairState = "asked" | "aside" | "choose" | "look" | "finance" | "fresh" | "same" | "off";

export interface Pair {
  position: SupplyPosition;
  order: SupplyOrder;
  /** Номер строки в поставке, с 1. */
  no: number;
  /** Номер скрина в поставке, с 1; null — строку вписали руками. */
  picture: number | null;
  state: PairState;
  /** Вопросы именно по этой строке, в порядке сервера. */
  asks: SupplyAsk[];
  /** Новая карточка, в которую попадёт строка. */
  fresh: SupplyNewCard | null;
  /** Остаток карточки сейчас и после прихода всего заказа. */
  stock: { now: number; after: number } | null;
}

const MONEY_FIELDS = new Set(["UNIT", "TOTAL", "AMOUNT", "BELONGS", "RATE", "PRICE_REASON", "FREE_REASON"]);

/** Ключ целой строки: у частей разделённой он «строка/номер». */
export const wholeKey = (key: string) => {
  const cut = key.lastIndexOf("/");
  return cut > 0 ? key.slice(0, cut) : key;
};

const fieldsWith = (proofs: SupplyProofs, status: string) =>
  Object.entries(proofs)
    .filter(([, p]) => p?.status === status)
    .map(([field]) => field);

export function pairState(p: SupplyPosition, asks: readonly SupplyAsk[], finance: boolean): PairState {
  if (p.state !== "ACTIVE") return "off";
  if (asks.length > 0) return "asked";
  if (fieldsWith(p.proofs, "BLOCKED").length > 0) return "aside";
  if (p.link === "OPEN") return "choose";
  const unseen = fieldsWith(p.proofs, "UNCONFIRMED");
  if (unseen.length > 0) return finance || unseen.some((f) => !MONEY_FIELDS.has(f)) ? "look" : "finance";
  return p.link === "NEW" ? "fresh" : "same";
}

/** Разделённую строку показывают её части, саму её — нет. CANCELLED — часть, которую собрали обратно или вернули домой. */
const visible = (p: SupplyPosition) => p.state !== "SPLIT" && p.state !== "CANCELLED";

export function pairsOf(view: SupplyView): Pair[] {
  const pictureNo = new Map<string, number>();
  for (const o of view.orders) for (const f of o.pictures) pictureNo.set(f.fileId, pictureNo.size + 1);
  const coming = new Map<string, number>();
  const all = view.orders.flatMap((order) => order.positions.filter(visible).map((position) => ({ order, position })));
  for (const { position: p } of all) {
    if (view.phase !== "CANCELLED" && p.state === "ACTIVE" && p.card && p.qty) coming.set(p.card.value, (coming.get(p.card.value) ?? 0) + Math.max(0, p.qty - p.received - p.closed));
  }
  return all.map(({ order, position: p }, i) => {
    const asks = view.questions.filter((q) => q.scope === p.key || q.scope === wholeKey(p.key));
    const place = p.places[0];
    return {
      position: p,
      order,
      no: i + 1,
      picture: place ? (pictureNo.get(place.fileId) ?? null) : null,
      state: pairState(p, asks, view.finance),
      asks,
      fresh: p.link === "NEW" ? (view.cards.find((c) => c.lines.some((l) => l.key === p.key)) ?? null) : null,
      stock: p.card ? { now: p.card.stock, after: p.card.stock + (coming.get(p.card.value) ?? 0) } : null,
    };
  });
}

const TODO: readonly PairState[] = ["asked", "aside", "choose", "look", "finance"];

/** Сначала то, что ждёт человека, в порядке заказа; проверенное — отдельно. */
export function split(pairs: readonly Pair[]): { todo: Pair[]; good: Pair[]; off: Pair[] } {
  return {
    todo: pairs.filter((p) => TODO.includes(p.state)),
    good: pairs.filter((p) => p.state === "same" || p.state === "fresh"),
    off: pairs.filter((p) => p.state === "off"),
  };
}

/** Вопросы не про строку: дубль на стыке, непрочитанное место, сумма, доставка. */
export function commonAsks(view: SupplyView, pairs: readonly Pair[]): SupplyAsk[] {
  const ofLines = new Set(pairs.flatMap((p) => p.asks.map((q) => q.id)));
  return view.questions.filter((q) => !ofLines.has(q.id));
}

/** Строка, к которой относится вопрос: для выбора товара и для показа пары рядом с вопросом. */
export function pairOf(pairs: readonly Pair[], ask: SupplyAsk): Pair | null {
  return pairs.find((p) => p.position.key === ask.scope) ?? pairs.find((p) => wholeKey(p.position.key) === ask.scope) ?? null;
}

/** Вопрос на экране: тот, что открыли, пока он не решён, потом — первый из оставшихся. */
export function currentAsk(asks: readonly SupplyAsk[], opened: string | null): SupplyAsk | null {
  return asks.find((q) => q.id === opened) ?? asks.find((q) => !q.hidden) ?? asks[0] ?? null;
}

const HEAD: Record<PairState, string> = {
  asked: "Нужен ответ",
  aside: "Отложено",
  choose: "Товар не выбран",
  look: "Сверьте со скрином",
  finance: "Цену сверит админ с «Финансами»",
  fresh: "Новый товар",
  same: "Совпадает",
  off: "Не в заказе",
};

export function headText(p: Pair): string {
  if (p.state !== "off") return HEAD[p.state];
  return p.position.state === "NOT_IN_DOCUMENT" ? "Больше нет на скринах" : "Убрали из заказа";
}

/** Почему пара ждёт человека — одной фразой. */
export function whyText(p: Pair): string {
  const ask = p.asks[0];
  if (ask) return ask.hidden ? "Вопрос о закупке. Ответит админ с правом «Финансы»" : (ask.reason ?? "");
  if (p.state === "aside") return "Без ответа заказ не зафиксировать";
  if (p.state === "choose") return "Не нашли точного совпадения в магазине";
  if (p.state === "look") return "Оба чтения дали одно и то же. Подтвердите, что на скрине так же";
  return "";
}

/** Чего нет в карточке магазина, хотя в заказе это указано. */
export const missingText = (card: SupplyShopCard) => card.missing.map((f) => FEATURE_LABEL[f] ?? f).join(", ");

/** Сколько пар в каждом из состояний, которые называет большая кнопка. */
export function waitingCounts(view: SupplyView, pairs: readonly Pair[]) {
  return {
    questions: view.questions.length,
    look: pairs.filter((p) => p.state === "look" || p.state === "finance").length,
    choose: pairs.filter((p) => p.state === "choose").length,
    onHand: view.fields.ON_HAND === "YES",
  };
}
