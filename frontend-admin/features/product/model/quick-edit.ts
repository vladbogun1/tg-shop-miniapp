/**
 * Быстрая правка цены прямо в списке — без мастера. Уходит отдельный `PATCH /products/{id}/quick`: новая цена и та,
 * что админ видел (`expectedPriceMinor`), — сервер отвечает 409 PRICE_CONFLICT, если цена за это время сдвинулась.
 * Остаток так не правят: для него «Исправить остаток» (model/shelf-fix.ts).
 */
import type { Schemas } from "@shop/core/api/schemas";
import { toMinor } from "@/lib/money";
import type { AdminProduct } from "./types";

export type QuickBody = Schemas["ProductQuickEditRequest"];

/** Цена в гривнах («1 250,50», «1250.5») → копейки > 0; иначе null. */
export function parsePriceMinor(raw: string): number | null {
  const t = raw.trim().replace(/\s/g, "");
  if (!/^\d+([.,]\d{1,2})?$/.test(t)) return null;
  const minor = toMinor(t);
  return minor > 0 ? minor : null;
}

export type PricePlan =
  | { ok: false; error: string }
  /** `noop` — цена та же: сохранять нечего. */
  | { ok: true; noop: boolean; body: QuickBody };

/** Проверка правки и тело запроса. */
export function planPriceEdit(p: AdminProduct, priceMinor: number): PricePlan {
  const compareAt = p.compareAtMinor ?? 0;
  if (compareAt > 0 && compareAt <= priceMinor) return { ok: false, error: "Цена должна быть меньше «старой цены» — поправьте её в товаре" };
  return { ok: true, noop: priceMinor === p.priceMinor, body: { priceMinor, expectedPriceMinor: p.priceMinor } };
}
