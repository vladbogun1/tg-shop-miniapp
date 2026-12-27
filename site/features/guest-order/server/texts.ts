import "server-only";

/** The texts of ordering without signing in, in the language of the URL — for GuestTextsProvider (i18n/guest-order). */
import type { Locale } from "@shop/core/i18n";
import { GUEST_ORDER_TEXTS } from "@shop/customer/i18n/guest-order";
import type { GuestTexts } from "@/i18n/guest-order";

export function guestTextsOf(locale: Locale): GuestTexts {
  return GUEST_ORDER_TEXTS[locale];
}
