"use client";

/**
 * «Залиште відгук — отримайте знижку» on a DELIVERED order: the review form of the whole order with its bonus coupon.
 * The bot reminder deep-links to this page (startapp=view_<id>), so the form has to be right here. Renders nothing
 * when there is nothing left to review.
 */
import { useReviewOrders } from "@shop/customer/review/use-review-orders";
import { motion } from "framer-motion";
import { MessageSquareHeart } from "lucide-react";
import { spring } from "@/lib/motion";
import { useT } from "@/i18n/context";
import { useAccessToken } from "@/lib/auth";
import { reviewsApi } from "@/features/reviews/api";
import { OrderDeck } from "@/features/reviews/ui/lazy";

export function OrderReviewsCard({ orderId }: { orderId: string }) {
  const t = useT();
  const token = useAccessToken();
  const { orders, changed } = useReviewOrders({ api: reviewsApi, orderId, enabled: !!token && !!orderId });
  const order = orders[0];
  if (!order) return null;

  return (
    <motion.section
      id="reviews"
      initial={{ opacity: 0, y: 12 }}
      animate={{ opacity: 1, y: 0 }}
      transition={spring}
      className="nb scroll-mt-24 border-[color-mix(in_srgb,var(--accent)_35%,var(--line))] p-4"
    >
      <h3 className="font-display flex items-center gap-2 text-[15px] font-bold text-[var(--ink)]">
        <MessageSquareHeart className="h-5 w-5 shrink-0 text-[var(--accent)]" strokeWidth={2.25} aria-hidden />
        {t("reviews.order.title")}
      </h3>
      <p className="mt-1 mb-3 text-[12px] text-[var(--muted)]">{t("reviews.pending.hint")}</p>
      <OrderDeck order={order} onChanged={changed} />
    </motion.section>
  );
}
