/** Правая сторона пары: какая карточка магазина стоит напротив строки заказа. */
import type { Pair } from "./ledger";
import type { SupplyShopCard } from "./types";

export interface GoodsSide {
  /** Выбранная или, пока выбора нет, самая похожая. */
  card: SupplyShopCard | null;
  /** Карточка ещё не выбрана, показана похожая: видно, что искали. */
  similar: boolean;
  title: string;
  variant: string | null;
  note: string | null;
  /** Ключ картинки магазина или готовый адрес у новой карточки. */
  picture: string | null;
}

function freshSide(pair: Pair, fresh: NonNullable<Pair["fresh"]>): GoodsSide {
  return {
    card: null,
    similar: false,
    title: fresh.values.CARD_TITLE || "Новая карточка",
    variant: fresh.lines.find((l) => l.key === pair.position.key)?.variant ?? null,
    note: "Появится в магазине скрытой",
    picture: fresh.values.CARD_PHOTOS?.split("\n")[0] || null,
  };
}

export function goodsOf(pair: Pair): GoodsSide {
  const p = pair.position;
  if (pair.fresh) return freshSide(pair, pair.fresh);
  const similar = p.card === null && p.link !== "NEW";
  // Общая только марка — это не «похожий»: чужое фото справа сбивает сильнее, чем пустое место.
  const card = p.card ?? (similar ? ([...p.fit, ...p.near].find((c) => c.close) ?? null) : null);
  if (!card) return { card: null, similar: false, title: "Товар не выбран", variant: null, note: null, picture: null };
  const note = similar ? "Похожий в магазине" : card.active ? null : "Скрыт с сайта";
  return { card, similar, title: card.title, variant: card.variant, note, picture: card.picture };
}
