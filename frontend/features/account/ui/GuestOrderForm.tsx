"use client";

/** Форма «добавить заказ, оформленный без входа» с аккаунтом, датами и деньгами Mini App. */
import { payableMinor } from "@shop/core/orders";
import { createGuestClaimApi } from "@shop/customer/order/claim-api";
import { GuestOrderClaim } from "@shop/customer/order/guest-claim";
import { useI18n } from "@/i18n/context";
import { apiPost } from "@/lib/api";
import { formatDate } from "@/lib/format";
import { money } from "@/lib/money";
import { useTelegram } from "@/platform/telegram";
import { displayNameOf } from "../model/profile";

const claimApi = createGuestClaimApi(apiPost);

export function GuestOrderForm({ onClose }: { onClose: () => void }) {
  const { t, locale } = useI18n();
  const { user } = useTelegram();
  const name = user ? displayNameOf(user, "") : "";
  return (
    <GuestOrderClaim
      api={claimApi}
      t={t}
      locale={locale}
      account={(user?.username && name !== `@${user.username}` ? `${name} (@${user.username})` : name) || null}
      describe={(o) => `${formatDate(o.createdAt)} · ${money(payableMinor(o), o.currency)}`}
      onClose={onClose}
    />
  );
}
