/**
 * Тексты отзывов на весь заказ на всех языках. Не в общем словаре: тот грузится на каждом маршруте, а эти фразы нужны
 * только купону и форме (бюджет бандла). Подключает их `deckKit`, экран грузится лениво вместе с ними.
 */
import type { Phrase } from "@shop/core/i18n";
import { reviewDeckEn } from "./review-deck-en";
import { reviewDeckRu, type ReviewDeckKey } from "./review-deck-ru";
import { reviewDeckUk } from "./review-deck-uk";
import type { ScopedTexts } from "./scoped-texts";

export const REVIEW_DECK_TEXTS: ScopedTexts<ReviewDeckKey, Phrase> = { ru: reviewDeckRu, uk: reviewDeckUk, en: reviewDeckEn };
