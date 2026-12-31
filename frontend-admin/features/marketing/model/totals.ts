/** Итог по всем ссылкам сразу, архивным тоже: их расход и заказы — та же наша реклама. */
import { PLACEMENT } from "./placement";
import type { AdLink, AdMoney, AdMoneyReport, AdRow } from "./types";

const ALL = "all";

export function totalRow(rows: AdRow[]): AdRow {
  const sum = (key: Exclude<keyof AdRow, "code">) => rows.reduce((n, r) => n + r[key], 0);
  return { code: ALL, clicks: sum("clicks"), signedIn: sum("signedIn"), checkouts: sum("checkouts"), orders: sum("orders"), sales: sum("sales") };
}

/**
 * Расход null, только если его не внесли ни по одной ссылке. В карточке заказ без себестоимости прячет прибыль целиком,
 * а здесь он один погасил бы итог всей рекламы: прибыль складывается из известных, сколько осталось за бортом — unknownCost.
 */
export function totalMoney(rows: AdMoney[]): AdMoney {
  const sum = (key: "revenueMinor" | "profitMinor" | "unknownCost" | "spendDays") => rows.reduce((n, r) => n + r[key], 0);
  const spent = rows.filter((r) => r.spendMinor !== null);
  return {
    code: ALL,
    revenueMinor: sum("revenueMinor"),
    profitMinor: sum("profitMinor"),
    unknownCost: sum("unknownCost"),
    preliminary: rows.some((r) => r.preliminary),
    spendMinor: spent.length ? spent.reduce((n, r) => n + (r.spendMinor ?? 0), 0) : null,
    spendDays: sum("spendDays"),
  };
}

/** Платные ссылки с переходами, но без внесённого расхода: из-за них общий расход меньше настоящего. */
export function withoutSpend(links: AdLink[], rows: AdRow[], money: AdMoney[]): number {
  return links.filter(
    (l) =>
      !l.system &&
      PLACEMENT[l.placement].paid &&
      rows.some((r) => r.code === l.code && r.clicks > 0) &&
      money.some((m) => m.code === l.code && m.spendMinor === null)
  ).length;
}

/** Цена одного перехода или продажи; null — делить не на что. Бесплатные ссылки не в счёт: они бы её занизили. */
export function unitCost(key: "clicks" | "sales", rows: AdRow[], money: AdMoney[]): number | null {
  const paid = money.filter((m) => m.spendMinor !== null);
  const spend = paid.reduce((n, m) => n + (m.spendMinor ?? 0), 0);
  const count = rows.filter((r) => paid.some((m) => m.code === r.code)).reduce((n, r) => n + r[key], 0);
  return spend > 0 && count > 0 ? Math.round(spend / count) : null;
}

export interface AdSummary {
  row: AdRow;
  /** null — денег этому админу не видно. */
  money: AdMoney | null;
  missingSpend: number;
  perClick: number | null;
  perSale: number | null;
}

export function summarize(links: AdLink[], rows: AdRow[], cash: AdMoneyReport | null): AdSummary {
  const row = totalRow(rows);
  if (!cash) return { row, money: null, missingSpend: 0, perClick: null, perSale: null };
  return {
    row,
    money: totalMoney(cash.rows),
    missingSpend: withoutSpend(links, rows, cash.rows),
    perClick: unitCost("clicks", rows, cash.rows),
    perSale: unitCost("sales", rows, cash.rows),
  };
}
