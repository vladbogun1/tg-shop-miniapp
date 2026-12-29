/** Расчёт прихода коробки: какие цены предложить, что ещё не решено и в каком порядке показывать. */
import { toMinor } from "@shop/core/money";
import { UNKNOWN } from "./count";
import type { SupplyBoxHead, SupplyPriceChoice, SupplyReceiptPreview, SupplyReceiptRow } from "./types";

export type PriceWay = NonNullable<SupplyPriceChoice["way"]>;

export interface PriceButton {
  way: PriceWay;
  minor: number;
  label: string;
}

/** Варианты одной карточки продаются по одной цене. */
const cardOf = (goods: string) => goods.split("/")[0];

/** Последнее решение о цене другого варианта этой же карточки. */
function sibling(row: SupplyReceiptRow, rows: readonly SupplyReceiptRow[]): { priceMinor: number; at: string } | null {
  let last: { priceMinor: number; at: string } | null = null;
  for (const r of rows) {
    const d = r.price?.decision;
    if (!d || r.goods === row.goods || cardOf(r.goods) !== cardOf(row.goods)) continue;
    if (!last || d.at > last.at) last = { priceMinor: d.priceMinor, at: d.at };
  }
  return last;
}

/**
 * Решение, которое ещё в силе. Если у другого варианта карточки позже подтвердили другую цену, это нужно
 * подтвердить заново: у товара она одна, и сервер разные не примет.
 */
export function agreedPrice(row: SupplyReceiptRow, rows: readonly SupplyReceiptRow[]): number | null {
  const mine = row.price?.decision;
  if (!mine) return null;
  const other = sibling(row, rows);
  return other && other.priceMinor !== mine.priceMinor && other.at > mine.at ? null : mine.priceMinor;
}

/** Готовые ответы на «Цена продажи?»; «Своя» есть всегда и сюда не входит. */
export function priceButtons(row: SupplyReceiptRow, rows: readonly SupplyReceiptRow[]): PriceButton[] {
  const p = row.price;
  if (!p) return [];
  const common = sibling(row, rows);
  if (common) return [{ way: "MANUAL", minor: common.priceMinor, label: "Общая цена" }];
  const out: PriceButton[] = [];
  if (p.priceMinor > 0) {
    const calculated = p.fresh && p.priceMinor === p.suggestedMinor;
    out.push({ way: "KEEP", minor: p.priceMinor, label: calculated ? "По расчёту" : p.fresh ? "Ваша цена" : "Оставить" });
  }
  if (p.suggestedMinor !== null && p.suggestedMinor > 0 && p.suggestedMinor !== p.priceMinor) {
    out.push({ way: "SUGGESTED", minor: p.suggestedMinor, label: "По расчёту" });
  }
  return out;
}

/** Что значит решение: предупреждения важнее, чем «было — стало». */
export function priceNotes(row: SupplyReceiptRow, minor: number, format: (minor: number) => string): { text: string; warn: boolean }[] {
  const p = row.price;
  if (!p) return [];
  const out: { text: string; warn: boolean }[] = [];
  if (p.unitMinor !== null && minor < p.unitMinor) out.push({ text: "Ниже закупки", warn: true });
  if (p.compareAtMinor !== null && p.compareAtMinor <= minor) out.push({ text: "Скидка закончится", warn: true });
  if (p.holders > 0 && minor !== p.priceMinor) out.push({ text: "Покупатель с бронью заплатит новую цену", warn: true });
  if (p.fresh) out.push({ text: "Цена новой карточки", warn: false });
  else out.push({ text: minor === p.priceMinor ? "Цена остаётся" : `Было ${format(p.priceMinor)}`, warn: false });
  return out;
}

/** Почему штуки не попадут на склад. */
export function asideReason(row: SupplyReceiptRow): string {
  if (row.goods.startsWith(UNKNOWN)) return "Нет в магазине";
  return row.state === "DISPUTED" ? "Пересчёты не совпали" : "Сверх заказа";
}

export interface Receipt {
  /** Спорные, потом то, что просто зачислим. */
  rows: SupplyReceiptRow[];
  /** Чего в коробке не было или приехала часть. */
  waiting: SupplyReceiptRow[];
  counted: number;
  /** Строки, у которых нужна цена. */
  priced: SupplyReceiptRow[];
  open: SupplyReceiptRow[];
  heldPeople: number;
  messages: number;
}

export function receiptOf(rows: readonly SupplyReceiptRow[]): Receipt {
  const priced = rows.filter((r) => r.price !== null);
  return {
    rows: [...rows.filter((r) => r.putAside > 0), ...rows.filter((r) => r.putAside === 0 && r.accepted + r.damaged > 0)],
    waiting: rows.filter((r) => r.waiting > 0),
    counted: rows.reduce((n, r) => n + (r.counted ?? 0), 0),
    priced,
    open: priced.filter((r) => agreedPrice(r, rows) === null),
    heldPeople: rows.reduce((n, r) => n + r.heldPeople, 0),
    messages: rows.reduce((n, r) => n + r.notified, 0),
  };
}

/** Цена, вписанная руками, в копейках; null — это ещё не цена. */
export function typedPrice(text: string): number | null {
  const clean = text.replace(/\s/g, "");
  if (!/^\d{1,7}([.,]\d{1,2})?$/.test(clean)) return null;
  const minor = toMinor(clean);
  return minor > 0 && minor <= PRICE_MAX ? minor : null;
}
const PRICE_MAX = 100_000_000;

export interface PlanItem {
  goods: string;
  title: string;
  picture: string | null;
  accepted: number;
}

/** Приход, который человек подтвердил: эти числа показывает сцена, пока поставка под ней меняется. */
export interface ReceivePlan {
  box: string;
  no: number;
  token: string;
  accepted: number;
  putAside: number;
  items: PlanItem[];
}

export function planOf(box: SupplyBoxHead, token: string, preview: SupplyReceiptPreview): ReceivePlan {
  const came = [...preview.rows.filter((r) => r.accepted > 0), ...preview.rows.filter((r) => r.accepted === 0 && r.putAside > 0)];
  return {
    box: box.id,
    no: box.no,
    token,
    accepted: preview.accepted,
    putAside: preview.putAside,
    items: came.map((r) => ({ goods: r.goods, title: [r.title, r.variant].filter(Boolean).join(" · ") || "Товар", picture: r.picture, accepted: r.accepted })),
  };
}

/** Перечитать расчёт за минуту до того, как истечёт его подпись. */
export function refreshIn(expiresAt: string | null, now: number): number | false {
  if (!expiresAt) return false;
  return Math.max(10_000, new Date(expiresAt).getTime() - now - 60_000);
}
