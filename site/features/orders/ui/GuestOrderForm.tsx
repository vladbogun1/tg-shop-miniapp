"use client";

/** The form «add an order placed without signing in» with this app's account, dates and money. */
import { payableMinor } from "@shop/core/orders";
import { createGuestClaimApi } from "@shop/customer/order/claim-api";
import { GuestOrderClaim } from "@shop/customer/order/guest-claim";
import { accountName, rememberedUser, useSession } from "@/features/auth";
import { useI18n } from "@/i18n/context";
import { authed, http } from "@/lib/api";
import { useFmt } from "@/lib/use-fmt";

const claimApi = createGuestClaimApi((path, body) => authed(() => http.post(path, body)));

export function GuestOrderForm({ onClose }: { onClose?: () => void }) {
  const { t, locale } = useI18n();
  const fmt = useFmt();
  // The name is what the browser remembers of the sign-in: worth showing only while the server confirms it.
  const account = useSession().status === "authed" ? accountName(rememberedUser()) : null;
  return (
    <GuestOrderClaim
      api={claimApi}
      t={t}
      locale={locale}
      account={account}
      describe={(o) => `${fmt.date(o.createdAt)} · ${fmt.money(payableMinor(o), o.currency)}`}
      onClose={onClose}
    />
  );
}
