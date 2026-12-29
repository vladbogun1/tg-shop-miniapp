/**
 * Тексты заказа без входа на всех языках. Не в общем словаре: нужны только сайту, на оформлении и странице
 * гостевого заказа. Сайт берёт их на сервере (features/guest-order/server/texts.ts) и отдаёт клиенту один язык.
 * Полноту языков и сирот проверяет scripts/check-i18n.mjs.
 */
import { guestOrderEn } from "./guest-order-en";
import { guestOrderRu } from "./guest-order-ru";
import { guestOrderUk } from "./guest-order-uk";
import type { ScopedTexts } from "./scoped-texts";

export type GuestOrderKey = keyof typeof guestOrderRu;

export const GUEST_ORDER_TEXTS: ScopedTexts<GuestOrderKey> = { ru: guestOrderRu, uk: guestOrderUk, en: guestOrderEn };
