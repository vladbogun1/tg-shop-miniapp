/** Подпись кнопки, за которой форма guest-claim: нужна только под списком заказов, поэтому не в общем словаре. */
import { guestAddEn } from "./guest-add-en";
import { guestAddRu } from "./guest-add-ru";
import { guestAddUk } from "./guest-add-uk";
import type { ScopedTexts } from "./scoped-texts";

export const GUEST_ADD_TEXTS: ScopedTexts<keyof typeof guestAddRu> = { ru: guestAddRu, uk: guestAddUk, en: guestAddEn };
