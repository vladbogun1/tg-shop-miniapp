/**
 * Вывод по ссылке за период одной фразой: окупается ли реклама. Порядок проверок важен: сначала то, из-за чего
 * считать нельзя (ссылка не работает, расход не внесён), потом «мало данных» и только затем деньги.
 */
import { money } from "@shop/core/money";
import type { AdMoney, AdRow } from "./types";

export type VerdictTone = "ok" | "warn" | "danger" | "neutral";
export interface Verdict {
  label: string;
  tone: VerdictTone;
  /** Что это значит и что сделать. */
  text: string;
}

/** Меньше этого — случайность, а не результат: одна продажа меняет вывод на противоположный. */
export const ENOUGH_CLICKS = 100;
export const ENOUGH_SALES = 3;
/** 500 ₴ без единой продажи — повод остановить и разобраться, не дожидаясь статистики. */
export const NO_SALES_SPEND_MINOR = 50_000;
/** ±10 % от расхода — «около нуля». */
const NEAR_ZERO = 0.1;

export interface VerdictInput {
  row: AdRow;
  /** null — нет права «Финансы» или деньги ещё грузятся. */
  money: AdMoney | null;
  /** За размещение платят. */
  paid: boolean;
}

/** Прибыль заказов минус расход; null — считать не из чего. */
export function resultMinor(m: AdMoney | null): number | null {
  return m === null || m.spendMinor === null || m.unknownCost > 0 ? null : m.profitMinor - m.spendMinor;
}

export function verdictOf({ row, money: m, paid }: VerdictInput): Verdict {
  const spend = m?.spendMinor ?? null;
  if (row.clicks === 0) {
    return spend
      ? { label: "Проверьте ссылку", tone: "danger", text: `Потрачено ${money(spend)}, а переходов нет. Похоже, в рекламе стоит другая ссылка.` }
      : { label: "Нет данных", tone: "neutral", text: "За эти дни по ссылке никто не перешёл." };
  }
  if (m === null) return { label: "Идёт", tone: "neutral", text: "Окупаемость видна тем, у кого есть право «Финансы»." };
  if (spend === null) {
    return paid
      ? { label: "Укажите расход", tone: "warn", text: "Без расхода не понять, окупается ли реклама. Внесите сумму, которую списал кабинет." }
      : { label: "Бесплатно", tone: "neutral", text: "За это размещение не платят: всё, что пришло, в плюс." };
  }
  if (row.sales === 0 && spend >= NO_SALES_SPEND_MINOR) {
    return { label: "Нет продаж", tone: "danger", text: `Уже потрачено ${money(spend)} без единой продажи. Лучше остановить и поменять ролик или товар.` };
  }
  if (row.clicks < ENOUGH_CLICKS && row.sales < ENOUGH_SALES) {
    return { label: "Рано судить", tone: "neutral", text: `Нужно хотя бы ${ENOUGH_CLICKS} переходов или ${ENOUGH_SALES} продажи.` };
  }
  if (m.unknownCost > 0) {
    return { label: "Нет себестоимости", tone: "warn", text: `Заказов без себестоимости: ${m.unknownCost}. Заполните её у товаров, и прибыль посчитается.` };
  }
  return moneyVerdict(m.profitMinor - spend, spend);
}

function moneyVerdict(result: number, spend: number): Verdict {
  if (Math.abs(result) <= spend * NEAR_ZERO) {
    return { label: "Около нуля", tone: "warn", text: "Прибыль едва покрывает рекламу. Не увеличивайте бюджет, попробуйте другой ролик." };
  }
  return result > 0
    ? { label: "Окупается", tone: "ok", text: `После рекламы осталось ${money(result)}. Можно продолжать.` }
    : { label: "В минус", tone: "danger", text: `Реклама съела на ${money(-result)} больше, чем принесла.` };
}
