/** ФОПы словами и числами, без React: шкала лимита, касса, доли, итог передачи заказов. */
import { money, toMajor, toMinor } from "@shop/core/money";
import { toPercent } from "@shop/core/percent";
import type { Cashier, MovedOrders, SellerPlan, SellerView } from "./types";

export function ordersText(n: number): string {
  const d = n % 10;
  const h = n % 100;
  if (d === 1 && h !== 11) return `${n} заказ`;
  return d >= 2 && d <= 4 && (h < 12 || h > 14) ? `${n} заказа` : `${n} заказов`;
}

export interface LimitBar {
  /** Уже получено (магазин и доход вне его), % лимита. */
  gotPct: number;
  /** Ещё придёт по открытым заказам, % лимита; вместе не больше 100. */
  expectedPct: number;
  state: "ok" | "near" | "over";
}

/** Последние 10 % лимита: тогда же приходит предупреждение в Telegram. */
const NEAR_SHARE = 0.1;

export function limitBar(s: Pick<SellerView, "receivedMinor" | "expectedMinor" | "otherIncomeMinor" | "limitMinor" | "leftMinor">): LimitBar | null {
  if (!s.limitMinor || s.leftMinor === null) return null;
  const limit = s.limitMinor;
  const pct = (minor: number) => Math.min(100, Math.max(0, toPercent(minor / limit)));
  const gotPct = pct(s.receivedMinor + s.otherIncomeMinor);
  const expectedPct = Math.min(100 - gotPct, pct(s.expectedMinor));
  const state = s.leftMinor <= 0 ? "over" : s.leftMinor <= limit * NEAR_SHARE ? "near" : "ok";
  return { gotPct, expectedPct, state };
}

/** Сумма с неразрывным пробелом перед ₴: на узком телефоне знак не уезжает на свою строку. */
const whole = (minor: number) => money(minor).replace(" ₴", "\u00a0₴");

export function leftText(leftMinor: number): string {
  if (leftMinor === 0) return "Лимит исчерпан";
  return leftMinor > 0 ? `Осталось ${whole(leftMinor)}` : `Лимит превышен на ${whole(-leftMinor)}`;
}

/** «50 %» — какую часть новых заказов получит этот ФОП при делении по обороту. */
export function sharePercent(s: Pick<SellerView, "share">, all: Pick<SellerView, "share">[]): number {
  const sum = all.reduce((acc, x) => acc + x.share, 0);
  return sum > 0 ? Math.round(toPercent(s.share / sum)) : 0;
}

export function cashierText(c: Cashier, first: Cashier | undefined): string {
  if (!c.own) return `Своей кассы нет: деньги за заказы приходят${first ? ` в кассу «${first.sellerName}»` : " в основную кассу"}`;
  const whose = c.merchantName ? ` · ${c.merchantName}` : "";
  if (!c.working) return `Касса без рабочего токена${whose}`;
  return `Своя касса ···· ${c.keyTail ?? ""}${whose}${c.server ? " (задана на сервере)" : ""}`;
}

export type CashierAction = "check" | "token" | "taxCodes" | "erase";

export function cashierActions(c: Cashier): CashierAction[] {
  if (c.server) return c.working ? ["check"] : [];
  if (!c.own) return ["token"];
  return c.working ? ["check", "token", "taxCodes", "erase"] : ["token", "taxCodes"];
}

export interface PlanForm {
  share: string;
  limit: string;
  other: string;
}

export function planForm(s: Pick<SellerView, "share" | "limitMinor" | "otherIncomeMinor">): PlanForm {
  return {
    share: String(s.share),
    limit: s.limitMinor ? String(toMajor(s.limitMinor)) : "",
    other: s.otherIncomeMinor ? String(toMajor(s.otherIncomeMinor)) : "",
  };
}

/** «7 211 598,50» → копейки; пусто → null; не сумма → undefined. */
export function amountMinor(text: string): number | null | undefined {
  const clean = text.replace(/[\s\u00a0₴]/g, "");
  if (clean === "") return null;
  return /^\d+([.,]\d{1,2})?$/.test(clean) ? toMinor(clean) : undefined;
}

const MAX_SHARE = 100;

/** Тело сохранения или null, если в форме ошибка. */
export function planOf(f: PlanForm): SellerPlan | null {
  const limit = amountMinor(f.limit);
  const other = amountMinor(f.other);
  const share = /^\d{1,3}$/.test(f.share.trim()) ? Number(f.share) : NaN;
  if (limit === undefined || other === undefined || !(share <= MAX_SHARE)) return null;
  return { share, otherIncomeMinor: other ?? 0, ...(limit === null ? {} : { limitMinor: limit }) };
}

export function movedText(r: MovedOrders, to: string): string {
  if (r.moved === 0) return "Ни один заказ передать не удалось";
  return `«${to}» получил ${ordersText(r.moved)}`;
}
