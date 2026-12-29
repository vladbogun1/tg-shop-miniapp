/**
 * Тексты формы «добавить заказ, оформленный без входа» на всех языках. Не в общем словаре: форма открывается по
 * нажатию и грузится отдельным чанком вместе с ними. Полноту языков и сирот проверяет scripts/check-i18n.mjs.
 */
import { guestClaimEn } from "./guest-claim-en";
import { guestClaimRu } from "./guest-claim-ru";
import { guestClaimUk } from "./guest-claim-uk";
import type { ScopedTexts } from "./scoped-texts";

export const GUEST_CLAIM_TEXTS: ScopedTexts<keyof typeof guestClaimRu> = { ru: guestClaimRu, uk: guestClaimUk, en: guestClaimEn };
