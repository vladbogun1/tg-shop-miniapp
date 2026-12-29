/** Деньги заказа на экране: подписи строк, причины расхождения и нужные курсы. Считает сервер. */
import type { SupplyAmount, SupplyOrderMoney, SupplyView } from "./types";

const HOME = "UAH";

const CHARGE: Partial<Record<string, string>> = {
  DISCOUNT: "Скидка",
  COUPON: "Купон",
  FREIGHT: "Доставка в заказе",
  FEE: "Комиссия",
  ROUNDING: "Округление",
  SERVICE: "Услуга",
};

/** Уже сидит в ценах товаров: показываем, но в сумму второй раз не входит. */
const INCLUDED = "INCLUDED";

const label = (a: SupplyAmount) => CHARGE[a.kind] ?? a.text ?? "Другая сумма";

export const chargeLabel = (a: SupplyAmount) => (a.belongs === INCLUDED ? `${label(a)} · уже в ценах` : label(a));

export const reduces = (a: SupplyAmount) => a.kind === "DISCOUNT" || a.kind === "COUPON" || a.amountMinor < 0;

/** Строки между «Товары» и «Получается»: итоги повторять незачем. */
export const charges = (m: SupplyOrderMoney) => m.amounts.filter((a) => a.kind !== "TOTAL" && a.kind !== "SUBTOTAL");

type Problem = SupplyOrderMoney["problems"][number];

const PROBLEM: Record<Problem, string> = {
  NO_LINES: "В заказе нет ни одного товара с ценой",
  NEGATIVE_AMOUNT: "Одна из сумм меньше нуля. Сверьте её со скрином",
  DISCOUNT_OVER_LINES: "Скидка больше стоимости товаров",
  TOTAL_DIFFERS: "Товары и расходы не дают сумму из оригинала. Сверьте количество и цены",
  NO_RATE: "Укажите курс, чтобы посчитать закупку в гривне",
};

export const problemText = (p: Problem) => PROBLEM[p];

const live = (view: SupplyView) => view.orders.filter((o) => o.money && o.fields.UPLOAD !== "SKIP");

/** Валюты заказов, которым нужен курс. */
export function ratesNeeded(view: SupplyView): string[] {
  const all = live(view).map((o) => o.fields.CURRENCY ?? "");
  return [...new Set(all.filter((c) => c !== "" && c !== HOME))];
}

/**
 * Сумма всей поставки для сводки. Один заказ — в его валюте; несколько в разных валютах одним числом не показать.
 * `missing` — на скрине итога нет, сверять не с чем: это не «сошлось».
 */
export function summaryMoney(view: SupplyView): { minor: number; currency: string; state: "ok" | "differs" | "missing" } | null {
  const orders = live(view);
  const currency = orders[0]?.fields.CURRENCY;
  if (!currency || orders.some((o) => o.fields.CURRENCY !== currency || o.money?.payableMinor == null)) return null;
  const differs = orders.some((o) => o.money?.problems.some((p) => p !== "NO_RATE"));
  const missing = orders.some((o) => !o.fields.TOTAL);
  return { minor: orders.reduce((sum, o) => sum + (o.money?.payableMinor ?? 0), 0), currency, state: differs ? "differs" : missing ? "missing" : "ok" };
}
