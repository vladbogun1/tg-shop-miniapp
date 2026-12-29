"use client";

/** «Ordered without signing in? Add the order» on the orders list, and the same form open at once on its own page. */
import { UserPlus } from "lucide-react";
import dynamic from "next/dynamic";
import { useState } from "react";
import { payableMinor } from "@shop/core/orders";
import { withChunkStub } from "@shop/ui/chunk-stub";
import { Button } from "@shop/ui/primitives";
import { useClientValue } from "@shop/ui/use-client-value";
import { accountName, rememberedUser } from "@/features/auth";
import { useI18n } from "@/i18n/context";
import { api } from "@/lib/api";
import { useFmt } from "@/lib/use-fmt";

const GuestOrderClaim = dynamic(() => withChunkStub(import("@shop/customer/order/guest-claim").then((m) => m.GuestOrderClaim)), {
  ssr: false,
  loading: () => <div className="shimmer h-56" aria-busy="true" />,
});

export function AddGuestOrder() {
  const { t } = useI18n();
  const [open, setOpen] = useState(false);
  if (open) return <GuestOrderForm onClose={() => setOpen(false)} />;
  return (
    <Button type="button" size="sm" wrap className="self-start" icon={<UserPlus className="h-4 w-4 shrink-0" strokeWidth={2.25} />} onClick={() => setOpen(true)}>
      {t("account.addGuestOrder")}
    </Button>
  );
}

export function GuestOrderForm({ onClose }: { onClose?: () => void }) {
  const { t, locale } = useI18n();
  const fmt = useFmt();
  const account = useClientValue(() => accountName(rememberedUser()), null);
  return (
    <GuestOrderClaim
      api={api.guestClaim}
      t={t}
      locale={locale}
      account={account}
      describe={(o) => `${fmt.date(o.createdAt)} · ${fmt.money(payableMinor(o), o.currency)}`}
      onClose={onClose}
    />
  );
}
