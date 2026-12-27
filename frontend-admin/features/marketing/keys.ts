import type { AdPeriod } from "./model/period";

/** Ключи кэша фичи «Реклама». */
export const marketingKeys = {
  all: () => ["ads"] as const,
  links: () => ["ads", "links"] as const,
  report: (p: AdPeriod) => ["ads", "report", p] as const,
  money: () => ["ads", "money"] as const,
  moneyOf: (p: AdPeriod) => ["ads", "money", p] as const,
  orders: (code: string, p: AdPeriod) => ["ads", "orders", code, p] as const,
};
