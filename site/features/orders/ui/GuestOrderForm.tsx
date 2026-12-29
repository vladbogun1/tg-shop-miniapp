"use client";

/** The form «add an order placed without signing in» with this app's account, dates and money. */
import { payableMinor } from "@shop/core/orders";
import { createGuestClaimApi } from "@shop/customer/order/claim-api";
import { GuestOrderClaim } from "@shop/customer/order/guest-claim";
import { useClientValue } from "@shop/ui/use-client-value";
import { accountName, rememberedUser } from "@/features/auth";
import { useI18n } from "@/i18n/context";
import { authedPost } from "@/lib/api";
import { useFmt } from "@/lib/use-fmt";

const claimApi = createGuestClaimApi(authedPost);

export function GuestOrderForm({ onClose }: { onClose?: () => void }) {
  const { t, locale } = useI18n();
  const fmt = useFmt();
  const account = useClientValue(() => accountName(rememberedUser()), null);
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
