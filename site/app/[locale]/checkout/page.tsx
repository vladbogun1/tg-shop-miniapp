import type { Metadata } from "next";
import { Suspense } from "react";
import { CheckoutView } from "@/features/checkout";
import { checkoutTextsOf } from "@/features/checkout/server/texts";
import { guestTextsOf } from "@/features/guest-order/server/texts";
import { alternates, makeT } from "@/i18n";
import { CheckoutTextsProvider } from "@/i18n/checkout";
import { GuestTextsProvider } from "@/i18n/guest-order";
import { localeOf, type LocaleParams } from "@/lib/route";

export async function generateMetadata({ params }: { params: LocaleParams }): Promise<Metadata> {
  const locale = await localeOf(params);
  return {
    title: makeT(locale)("checkout.title"),
    alternates: alternates("/checkout", locale),
    robots: { index: false, follow: false },
  };
}

export default async function CheckoutPage({ params }: { params: LocaleParams }) {
  // Тексты оформления одного языка — с сервера, а не все три в бандле.
  const locale = await localeOf(params);
  return (
    <CheckoutTextsProvider texts={checkoutTextsOf(locale)}>
      <GuestTextsProvider texts={guestTextsOf(locale)}>
        {/* useSearchParams (?guest=1) needs a Suspense boundary on a statically rendered page. */}
        <Suspense fallback={<div className="min-h-dvh" />}>
          <CheckoutView />
        </Suspense>
      </GuestTextsProvider>
    </CheckoutTextsProvider>
  );
}
