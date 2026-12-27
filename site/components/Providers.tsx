"use client";

/**
 * App-wide client providers: TanStack Query, the language (from the route), the cart drawer, the
 * server-cart sync of a signed-in customer and the toast. Also tells the server which language this customer reads once they are signed in —
 * the bot then writes to them in it (same as the Mini App's POST /api/me/locale).
 */
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { STALE_TIME } from "@shop/core/query";
import { useEffect, useState } from "react";
import { AdConsent } from "@/components/AdConsent";
import { Analytics } from "@/components/Analytics";
import { CartDrawer } from "@/features/cart/view/CartDrawer";
import { CompareModal } from "@/features/compare/view/CompareModal";
import { CustomerConfirmHost } from "@shop/ui/confirm/customer";
import { UiLookProvider } from "@shop/ui/look";
import { MotionProvider } from "@shop/ui/motion-provider";
import { Toaster } from "@shop/ui/toast";
import { I18nProvider, useT } from "@/i18n/context";
import type { Locale } from "@shop/core/i18n";
import { ads } from "@/lib/ads";
import { api } from "@/lib/api";
import { CartSync } from "@/features/cart";
import { CompareTabSync } from "@/features/compare";
import { PreorderHoldsSync } from "@/features/cart";
import { useSession } from "@/features/auth";

function makeClient() {
  return new QueryClient({
    defaultOptions: {
      queries: { retry: 1, staleTime: STALE_TIME.list, refetchOnWindowFocus: false },
    },
  });
}

/** A visit from an ad belongs to the customer who is signed in here. */
function AdClaim() {
  const { status } = useSession();
  useEffect(() => {
    if (status === "authed") ads.claim();
  }, [status]);
  return null;
}

function LocaleSync({ locale }: { locale: Locale }) {
  const { status } = useSession();
  useEffect(() => {
    if (status !== "authed") return;
    api.setLocale(locale).catch(() => {
      /* a preference that failed to sync is not worth bothering anyone about */
    });
  }, [status, locale]);
  return null;
}

/**
 * Focus rings are for keyboard users only. Browsers also treat focus moved by script (a menu handing
 * focus back to its button) and any focused text field as :focus-visible, so a mouse click left a
 * ring behind. Track how the person is interacting and let CSS hide rings while it's the pointer.
 */
function InputModality() {
  useEffect(() => {
    const root = document.documentElement;
    const pointer = () => root.setAttribute("data-input", "pointer");
    const keyboard = (e: KeyboardEvent) => {
      // e.key can be undefined: Chrome on Android fires keydown without it on autofill (prod errors on /checkout).
      if (e.key === "Tab" || e.key?.startsWith("Arrow") || e.key === "Escape") root.setAttribute("data-input", "keyboard");
    };
    window.addEventListener("pointerdown", pointer, true);
    window.addEventListener("keydown", keyboard, true);
    return () => {
      window.removeEventListener("pointerdown", pointer, true);
      window.removeEventListener("keydown", keyboard, true);
    };
  }, []);
  return null;
}

function SiteConfirmHost() {
  const t = useT();
  return <CustomerConfirmHost labels={{ confirm: t("common.confirm"), cancel: t("common.cancel") }} />;
}

export function Providers({ locale, children }: { locale: Locale; children: React.ReactNode }) {
  const [client] = useState(makeClient);
  return (
    <QueryClientProvider client={client}>
      <UiLookProvider look="site">
      <MotionProvider>
      <I18nProvider locale={locale}>
        <InputModality />
        <LocaleSync locale={locale} />
        <CartSync />
        <PreorderHoldsSync />
        <Analytics />
        <AdClaim />
        {children}
        <AdConsent />
        <CartDrawer />
        <CompareTabSync />
        <CompareModal />
        <Toaster />
        <SiteConfirmHost />
      </I18nProvider>
      </MotionProvider>
      </UiLookProvider>
    </QueryClientProvider>
  );
}
