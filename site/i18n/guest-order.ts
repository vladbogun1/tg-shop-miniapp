"use client";

/**
 * `t` of ordering without signing in: the app dictionary plus guest-order. The texts of one language come from
 * the server (features/guest-order/server/texts.ts) through `GuestTextsProvider` on two pages: the checkout and /o/<id>.
 *
 * Shared order components (payment, cancellation, chat) also run on a signed-in customer's page, where there is no
 * provider: they use {@link useGuestTOrNull} and keep the usual wording on null.
 */
import { createContext, createElement, type ReactNode, useContext, useMemo } from "react";
import type { GuestOrderKey } from "@shop/customer/i18n/guest-order";
import { withLocaleTexts } from "@shop/customer/i18n/scoped-texts";
import { useI18n } from "./context";

export type GuestTexts = Record<GuestOrderKey, string>;

const GuestTextsContext = createContext<GuestTexts | null>(null);

export function GuestTextsProvider({ texts, children }: { texts: GuestTexts; children: ReactNode }) {
  return createElement(GuestTextsContext.Provider, { value: texts }, children);
}

export function useGuestTOrNull() {
  const { t, locale } = useI18n();
  const texts = useContext(GuestTextsContext);
  return useMemo(() => (texts ? withLocaleTexts(t, locale, texts) : null), [t, locale, texts]);
}

export type GuestT = NonNullable<ReturnType<typeof useGuestTOrNull>>;

export function useGuestT(): GuestT {
  const t = useGuestTOrNull();
  if (!t) throw new Error("useGuestT: no GuestTextsProvider (the page passes the texts from the server)");
  return t;
}
