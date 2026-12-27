"use client";

/** The order was cancelled because nobody paid for it in time: the way to order again. */
import { Ban, ShoppingCart } from "lucide-react";
import { useRouter } from "next/navigation";
import { useState } from "react";
import type { OrderDetail } from "@shop/core/types";
import { Button } from "@shop/ui/primitives";
import { toast } from "@shop/ui/toast";
import { ButtonLink } from "@/components/ui/ButtonLink";
import { type GuestT, useGuestTOrNull } from "@/i18n/guest-order";
import { useI18n } from "@/i18n/context";
import { useCart } from "@/features/cart";
import { api } from "@/lib/api";
import { Notice as ToneNotice } from "./PaymentStates";

export function TimeoutNotice({ order }: { order: OrderDetail }) {
  const { t, href } = useI18n();
  const guestT = useGuestTOrNull();
  if (guestT) return <GuestTimeout order={order} t={guestT} />;
  return (
    <Notice title={t("pay.timeout")} text={t("pay.timeoutText")}>
      <ButtonLink href={href("/catalog")} variant="surface" size="sm" className="mt-3">
        {t("common.toCatalog")}
      </ButtonLink>
    </Notice>
  );
}

function Notice(p: { title: string; text: string; children: React.ReactNode }) {
  return <ToneNotice tone="danger" icon={<Ban className="h-5 w-5" strokeWidth={2} />} {...p} />;
}

/** A guest has an hour, not a day, and no list of orders: the same items go back to the cart in one press. */
function GuestTimeout({ order, t }: { order: OrderDetail; t: GuestT }) {
  const { href } = useI18n();
  const router = useRouter();
  const add = useCart((s) => s.add);
  const [busy, setBusy] = useState(false);

  async function rebuild() {
    setBusy(true);
    const found = await Promise.all(order.items.map((it) => currentProduct(it)));
    let added = 0;
    for (const f of found) {
      if (!f) continue;
      add(f.product, f.variant, f.quantity);
      added++;
    }
    if (added > 0) {
      router.push(href("/cart"));
      return;
    }
    setBusy(false);
    toast.error(t("guest.timeout.none"));
  }

  return (
    <Notice title={t("guest.timeout.title")} text={t("guest.timeout.text")}>
      <Button
        type="button"
        variant="accent"
        size="sm"
        className="mt-3"
        loading={busy}
        icon={<ShoppingCart className="h-4 w-4" strokeWidth={2.25} />}
        onClick={() => void rebuild()}
      >
        {t("guest.timeout.rebuild")}
      </Button>
    </Notice>
  );
}

/** The line's product as it is sold now; null — gone, out of stock, or not something the customer chose. */
async function currentProduct(it: OrderDetail["items"][number]) {
  if (!it.productId || it.gift || it.autoGift) return null;
  const product = await api.productById(it.productId).catch(() => null);
  if (!product) return null;
  const variant = it.variantId ? (product.variants?.find((v) => v.id === it.variantId) ?? null) : null;
  if (it.variantId && !variant) return null;
  return ((variant ?? product).stock ?? 0) > 0 ? { product, variant, quantity: it.quantity } : null;
}
