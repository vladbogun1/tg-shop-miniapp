/** Что приложение даёт общему экрану отзывов: свои картинки, звёзды, кнопку копирования, форматы и отклик. */
import type { ReactNode } from "react";
import type { Locale, LooseT } from "@shop/core/i18n";
import type { PhotoSrc } from "@shop/ui/review";
import { REVIEW_DECK_TEXTS } from "../i18n/review-deck";
import { withScopedTexts } from "../i18n/scoped-texts";
import type { ReviewApi } from "./api";

export interface DeckKit {
  api: Pick<ReviewApi, "uploadPhoto" | "submitOrder" | "orders">;
  t: LooseT;
  money: (minor: number) => string;
  date: (iso: string) => string;
  image: (src: string | null, alt: string) => ReactNode;
  /** Адрес фото отзыва по его ключу в хранилище. */
  photoSrc: PhotoSrc;
  stars: (p: { value: number; onChange: (n: number) => void; labelId: string; disabled: boolean }) => ReactNode;
  copy: (code: string) => ReactNode;
  /** Предел длины текста отзыва. */
  maxLength: number;
  /** На широком экране купон встаёт слева от формы. */
  wide?: boolean;
  /** Тактильный отклик: нажатие и успешная отправка. */
  tap?: () => void;
  success?: () => void;
}

/** Набор приложения; к его `t` добавляются тексты этого экрана, а «₴» не отрывается от числа. */
export function deckKit(locale: Locale, own: DeckKit): DeckKit {
  return { ...own, money: (minor) => own.money(minor).replace(/ /g, "\u00A0"), t: withScopedTexts(own.t, locale, REVIEW_DECK_TEXTS) };
}
