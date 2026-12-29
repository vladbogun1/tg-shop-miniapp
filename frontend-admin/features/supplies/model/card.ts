/** Карточка нового товара: разбор составных полей и их связь с частями, которые умеет переделать ИИ. */
import type { ProductSpecs } from "@shop/core/catalog";
import type { CardsCommand, SupplyField, SupplyNewCard } from "./types";

type Part = NonNullable<CardsCommand["parts"]>[number];

export const PART_OF: Partial<Record<SupplyField, Part>> = {
  CARD_TITLE: "TITLE",
  CARD_BRAND: "BRAND",
  CARD_CATEGORY: "CATEGORY",
  CARD_TEXT: "TEXT",
  CARD_SPECS: "SPECS",
  CARD_PHOTOS: "PHOTOS",
};

/** Слова для «Не хватает: …». */
export const FIELD_LABEL_CARD: Partial<Record<SupplyField, string>> = {
  CARD_TITLE: "название",
  CARD_CATEGORY: "категория",
  CARD_PHOTOS: "фото",
  CARD_SPECS: "обязательные характеристики",
};

/** Характеристики хранятся текстом; испорченный текст — пустая форма, а не упавший экран. */
export function specsOf(json: string): ProductSpecs {
  if (json === "") return {};
  try {
    const got: unknown = JSON.parse(json);
    return got !== null && typeof got === "object" && !Array.isArray(got) ? (got as ProductSpecs) : {};
  } catch {
    return {};
  }
}

export const photosOf = (value: string) => value.split("\n").filter((x) => x !== "");

export const MAX_PHOTOS = 10;
/** То, что примет сервер; список закрытый, чтобы телефон не предлагал видео. */
export const PHOTO_TYPES = "image/jpeg,image/png,image/webp,image/avif,image/heic";

/** Новый список или объяснение, почему ссылку не взять. */
export function addPhoto(list: readonly string[], typed: string): string[] | string {
  const link = typed.trim();
  if (!/^https?:\/\/\S{1,1000}$/.test(link)) return "Нужна ссылка, которая начинается с https://";
  if (list.includes(link)) return "Это фото уже добавлено";
  if (list.length >= MAX_PHOTOS) return `Не больше ${MAX_PHOTOS} фото`;
  return [...list, link];
}

/** Чего не хватает карточке сейчас. Цены здесь нет: её подтверждают при приёмке. */
export const lacks = (card: Pick<SupplyNewCard, "missing">) => card.missing.filter((f) => f !== "CARD_PRICE");

/** ИИ занят карточкой: ждёт очереди или уже заполняет. */
export const preparing = (card: Pick<SupplyNewCard, "state">) => card.state === "WAITING" || card.state === "WORKING";
