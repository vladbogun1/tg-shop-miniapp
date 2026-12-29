"use client";

/** «Замовляли без входу? Додати замовлення» под списком заказов: форма одна с сайтом (@shop/customer/order/guest-claim). */
import { UserPlus } from "lucide-react";
import dynamic from "next/dynamic";
import { useState } from "react";
import { payableMinor } from "@shop/core/orders";
import { withChunkStub } from "@shop/ui/chunk-stub";
import { Button } from "@shop/ui/primitives";
import { useI18n } from "@/i18n/context";
import { customerApi } from "@/lib/api";
import { formatDate } from "@/lib/format";
import { money } from "@/lib/money";
import { haptic, useTelegram } from "@/platform/telegram";
import { displayNameOf } from "../model/profile";

const GuestOrderClaim = dynamic(() => withChunkStub(import("@shop/customer/order/guest-claim").then((m) => m.GuestOrderClaim)), {
  ssr: false,
  loading: () => <div className="shimmer h-56 rounded-[var(--r-card)]" aria-busy="true" />,
});

export function AddGuestOrder() {
  const { t, locale } = useI18n();
  const { user } = useTelegram();
  const [open, setOpen] = useState(false);
  if (!open) {
    return (
      <Button
        type="button"
        size="sm"
        wrap
        fullWidth
        icon={<UserPlus className="h-4 w-4 shrink-0" strokeWidth={2.5} />}
        onClick={() => {
          haptic();
          setOpen(true);
        }}
      >
        {t("account.addGuestOrder")}
      </Button>
    );
  }
  const name = user ? displayNameOf(user, "") : "";
  return (
    <GuestOrderClaim
      api={customerApi.guestClaim}
      t={t}
      locale={locale}
      account={(user?.username && name !== `@${user.username}` ? `${name} (@${user.username})` : name) || null}
      describe={(o) => `${formatDate(o.createdAt)} · ${money(payableMinor(o), o.currency)}`}
      onClose={() => setOpen(false)}
    />
  );
}
