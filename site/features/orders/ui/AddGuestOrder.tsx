"use client";

/** «Ordered without signing in? Add the order» under the orders list; the form loads on the press. */
import { UserPlus } from "lucide-react";
import dynamic from "next/dynamic";
import { useState } from "react";
import { GUEST_ADD_TEXTS } from "@shop/customer/i18n/guest-add";
import { withChunkStub } from "@shop/ui/chunk-stub";
import { Button } from "@shop/ui/primitives";
import { useI18n } from "@/i18n/context";

const GuestOrderForm = dynamic(() => withChunkStub(import("./GuestOrderForm").then((m) => m.GuestOrderForm)), {
  ssr: false,
  loading: () => <div className="shimmer h-56" aria-busy="true" />,
});

export function AddGuestOrder() {
  const { locale } = useI18n();
  const [open, setOpen] = useState(false);
  if (open) return <GuestOrderForm onClose={() => setOpen(false)} />;
  return (
    <Button type="button" size="sm" wrap className="self-start" icon={<UserPlus className="h-4 w-4 shrink-0" strokeWidth={2.25} />} onClick={() => setOpen(true)}>
      {GUEST_ADD_TEXTS[locale]["account.addGuestOrder"]}
    </Button>
  );
}
