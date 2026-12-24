"use client";

/** Orders waiting for reviews on the website: the shared deck with the site's pictures, stars and formats. */
import type { OrderReviews } from "@shop/core/types";
import { deckKit } from "@shop/customer/review/deck-kit";
import { ReviewOrders } from "@shop/customer/review/orders";
import { CopyButton } from "@/components/ui/CopyButton";
import { useI18n } from "@/i18n/context";
import { api } from "@/lib/api";
import { Image, resolveImageSrc } from "@/lib/image";
import { useFmt } from "@/lib/use-fmt";
import { REVIEW_MAX } from "./ReviewForm";
import { StarInput } from "./StarInput";

export function PendingOrders({ orders, focus, onChanged }: { orders: OrderReviews[]; focus: string | null; onChanged: (order: OrderReviews) => void }) {
  const { t, locale } = useI18n();
  const fmt = useFmt();
  const kit = deckKit(locale, {
    api: api.reviews,
    t,
    money: (minor) => fmt.money(minor),
    date: (iso) => fmt.date(iso),
    image: (src, alt) => <Image src={src} alt={alt} size={140} className="h-full w-full" />,
    photoSrc: resolveImageSrc,
    stars: ({ value, onChange, labelId, disabled }) => <StarInput value={value} onChange={onChange} labelId={labelId} disabled={disabled} />,
    copy: (code) => <CopyButton value={code} label={t("reviews.bonus.code")} />,
    maxLength: REVIEW_MAX,
    wide: true,
  });
  return <ReviewOrders orders={orders} focus={focus} kit={kit} onChanged={onChanged} />;
}
