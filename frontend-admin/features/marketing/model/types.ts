/** Типы раздела «Реклама»: ответы из OpenAPI, где уточнено, что бывает null. */
import type { Schemas } from "@shop/core/api/schemas";

export type AdPlacement = Schemas["AdLinkDto"]["placement"];
export type AdTarget = Schemas["AdLinkDto"]["target"];

export type AdLink = Omit<Schemas["AdLinkDto"], "targetId" | "targetTitle" | "targetQuery" | "url"> & {
  targetId: string | null;
  /** null — товара или раздела больше нет. */
  targetTitle: string | null;
  targetQuery: string | null;
  /** null — вставлять нечего: общая строка «TikTok без метки» или цель удалена. */
  url: string | null;
};

export interface AdLinkInput {
  /** Случайный на каждое открытие формы: двойное нажатие создаёт одну ссылку. */
  requestId: string;
  name: string;
  placement: AdPlacement;
  target: AdTarget;
  targetId: string | null;
  targetQuery: string | null;
  locale: AdLocale;
}

export type AdLocale = "uk" | "ru" | "en";
export type AdLinkPatch = { name?: string; archived?: boolean };

export type AdRow = Schemas["AdRowDto"];
/** Все ссылки вместе за час, день или неделю; сумма точек равна сумме строк. */
export type AdPoint = Schemas["AdPointDto"];
export type AdMoneyPoint = Schemas["AdMoneyPointDto"];
export type AdReport = Schemas["AdReportDto"];
export type AdOrder = Omit<Schemas["AdOrderDto"], "status"> & { status: "NEW" | "APPROVED" | "SHIPPED" | "DELIVERED" | "REJECTED" };

export type AdMoney = Omit<Schemas["AdMoneyDto"], "spendMinor"> & {
  /** null — расход никто не вносил (это не то же, что 0). */
  spendMinor: number | null;
};
export type AdSpendDay = Omit<Schemas["AdSpendDto"], "currency" | "fxRate"> & { currency: AdCurrency; fxRate: number | null };
export interface AdMoneyReport {
  rows: AdMoney[];
  spend: AdSpendDay[];
  series: AdMoneyPoint[];
  /** Курс, введённый в прошлый раз. */
  lastRate: number | null;
}

export type AdCurrency = "UAH" | "USD";
export interface AdSpendInput {
  date: string;
  currency: AdCurrency;
  inputMinor: number;
  fxRate: number | null;
}
