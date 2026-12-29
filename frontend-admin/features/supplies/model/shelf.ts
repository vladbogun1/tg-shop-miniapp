/** Показ товаров поставки покупателям: чего не хватает карточке и какую открыть первой. */
import type { SupplyShelfCard } from "./types";

export type Lack = SupplyShelfCard["missing"][number];

export const LACK: Record<Lack, string> = { PRICE: "цена", CATEGORY: "категория", PHOTO: "фото", SPECS: "характеристики" };

/** Шаг окна товара, на котором это заполняют. */
export const LACK_STEP = { PRICE: "pricing", CATEGORY: "category", PHOTO: "photos", SPECS: "specs" } as const satisfies Record<Lack, string>;

/** Человек ещё не решил, показывать ли товар. «Показан» с тех пор скрыли — снова не решено. */
export const undecided = (c: SupplyShelfCard) => !c.active && !c.archived && (c.plan === null || c.plan.state === "SHOWN");

export function shelfState(c: SupplyShelfCard): { text: string; ready: boolean } {
  if (c.archived) return { text: "В архиве", ready: false };
  if (c.active) return { text: "На сайте", ready: true };
  if (c.plan?.state === "KEEP_HIDDEN") return { text: "Решили не показывать", ready: true };
  if (c.missing.length > 0) return { text: `Не хватает: ${c.missing.map((m) => LACK[m]).join(", ")}`, ready: false };
  if (c.plan?.state === "LATER") return { text: "Покажем после прихода", ready: true };
  return { text: "Скрыт · проверьте карточку", ready: true };
}

/** Какую карточку открыть большой кнопкой: сначала ту, где есть что заполнить, либо ту, что готова к показу. */
export const nextCard = (cards: readonly SupplyShelfCard[], step: "COMPLETE_CARDS" | "PUBLISH"): SupplyShelfCard | undefined =>
  cards.find((c) => undecided(c) && c.missing.length > 0 === (step === "COMPLETE_CARDS"));
