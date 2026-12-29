import type { Metadata } from "next";
import { shortOrderId } from "@shop/core/format";
import { GuestOrderView } from "@/features/guest-order";
import { guestTextsOf } from "@/features/guest-order/server/texts";
import { makeT } from "@/i18n";
import { GuestTextsProvider } from "@/i18n/guest-order";
import { localeOf } from "@/lib/route";

type Params = Promise<{ locale: string; id: string }>;

export function generateStaticParams() {
  return [];
}

export async function generateMetadata({ params }: { params: Params }): Promise<Metadata> {
  const locale = await localeOf(params);
  const { id } = await params;
  return {
    title: makeT(locale)("order.title", { id: shortOrderId(id) }),
    robots: { index: false, follow: false },
    referrer: "no-referrer",
  };
}

/** The order of a customer who did not sign in; letters link here (`/o/<id>#<token>`). */
export default async function GuestOrderPage({ params }: { params: Params }) {
  const locale = await localeOf(params);
  const { id } = await params;
  return (
    <GuestTextsProvider texts={guestTextsOf(locale)}>
      <GuestOrderView id={id} />
    </GuestTextsProvider>
  );
}
