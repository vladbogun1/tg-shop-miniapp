import type { Metadata } from "next";
import { GuestOrderForm } from "@/features/orders/view/GuestOrderForm";
import { makeT } from "@/i18n";
import { localeOf, type LocaleParams } from "@/lib/route";

export async function generateMetadata({ params }: { params: LocaleParams }): Promise<Metadata> {
  const locale = await localeOf(params);
  return { title: makeT(locale)("account.orders"), robots: { index: false, follow: false } };
}

/** Add an order placed without signing in: the page of a guest's order opened from a letter leads here. */
export default function AddGuestOrderPage() {
  return <GuestOrderForm />;
}
