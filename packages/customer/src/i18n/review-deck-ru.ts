/** Тексты отзывов на весь заказ (купон и форма) — Russian, источник ключей; перевод — `review-deck-uk.ts`, `review-deck-en.ts`. */
import type { PluralPhrase } from "@shop/core/i18n";

export const reviewDeckRu = {
  "reviews.deck.upTo": "до {sum}",
  "reviews.deck.start": "Поставьте оценку — и скидка начнёт расти",
  "reviews.deck.draft": "Отправьте отзывы, чтобы получить",
  "reviews.deck.moderation": "Промокод придёт после проверки отзывов",
  "reviews.deck.yours": "Промокод ваш",
  "reviews.deck.top": "Максимум за этот заказ — {d}",
  "reviews.deck.next": { one: "Фото ещё {n} товара — и будет {d}", few: "Фото ещё {n} товаров — и будет {d}", many: "Фото ещё {n} товаров — и будет {d}", other: "Фото ещё {n} товаров — и будет {d}" },
  "reviews.deck.max": "Это максимум для этого заказа",
  "reviews.deck.spent": "Скидку за этот заказ вы уже получили. Отзыв всё равно поможет другим покупателям.",
  "reviews.deck.gain": "Добавьте фото — скидка станет {d}",
  "reviews.deck.rating": "Оценка товара",
  "reviews.deck.text": "Текст отзыва",
  "reviews.deck.done": "Отзыв отправлен",
  "reviews.deck.missing.both": "Поставьте оценку и напишите пару слов",
  "reviews.deck.missing.rating": "Осталось поставить оценку",
  "reviews.deck.missing.text": "Осталось написать пару слов — от {n} символов",
  "reviews.deck.missing.photoLoading": "Фото ещё загружается…",
  "reviews.deck.missing.photoFailed": "Фото не загрузилось: повторите или уберите его",
  "reviews.deck.unfinished": "Этот отзыв не дописан.",
  "reviews.deck.nextItem": "Дальше",
  "reviews.deck.skip": "Пропустить",
  "reviews.deck.sendMany": { one: "Отправить {n} отзыв", few: "Отправить {n} отзыва", many: "Отправить {n} отзывов", other: "Отправить {n} отзыва" },
  "reviews.deck.sendWithout": "Отправить без него",
  "reviews.deck.thanks": "Спасибо! Отзывы уже на сайте.",
  "reviews.deck.thanksModeration": "Спасибо! Отзывы появятся на сайте после проверки.",
  "reviews.deck.received": "Получен {date}",
  "reviews.deck.worth": "скидка {d}",
  "reviews.deck.open": "Оценить",
  "reviews.deck.first": "С фото товара — {d}",
  "reviews.deck.willGet": "После отправки скидка станет {d}",
};

export type ReviewDeckKey = keyof typeof reviewDeckRu;

/** Фраза остаётся фразой, плюрал — плюралом. */
export type ReviewDeckDictionary = { [K in ReviewDeckKey]: (typeof reviewDeckRu)[K] extends string ? string : PluralPhrase };
