"use client";

/** Checkout hooks: prefill from the last order, and the payment option the customer can pick. */
import { useQuery } from "@tanstack/react-query";
import { siteCheckoutKeys } from "@shop/customer/checkout/keys";
import { meKeys } from "@shop/customer/account/keys";
import { useEffect, useRef, useState } from "react";
import { useLatest } from "@shop/ui/use-latest";
import { useOnlinePaymentOnly } from "@shop/customer/checkout/online-payment-only";
import { isOnDelivery, useChosenPayment } from "@shop/customer/checkout/payment-choice";
import { giftProgress, guaranteedDiscountMinor, type GiftChoice } from "@shop/core/giftcase";
import type { NpOrderDetail } from "@shop/customer/delivery/contract";
import type { DeliveryTab } from "@shop/customer/delivery/tabs";
import type { DeliveryDraftState } from "@shop/customer/delivery/use-delivery-draft";
import { useI18n } from "@/i18n/context";
import { api } from "@/lib/api";
import { guestApi } from "@/lib/guest-api";
import { useGift } from "@/features/gift";
import { takeFormDraft } from "./model/form-draft";
import { usePromoPreview } from "./ui/PromoField";

/** Does the shop take orders without signing in now? Asked only for a confirmed guest; a failure means "no". */
export function useGuestOffer(enabled: boolean) {
  return useQuery({ queryKey: siteCheckoutKeys.guestOffer(), queryFn: () => guestApi.offer(), enabled, retry: 1 });
}

/** Back from the sign-in page: puts back what was typed before it (once, when the form opens). */
export function useRestoredForm(d: DeliveryDraftState, target: { setPhone: (v: string) => void; setComment: (v: string) => void }) {
  const latest = useLatest({ d, target });
  useEffect(() => {
    const kept = takeFormDraft();
    if (!kept) return;
    const { d: live, target: out } = latest.current;
    const { recipient, courier, tab, city, warehouse } = kept.delivery;
    live.setRecipient(recipient);
    live.setCourier(courier);
    out.setPhone(kept.phone);
    out.setComment(kept.comment);
    // Nothing chosen yet: leave the delivery to the last order.
    if (!city && !warehouse) return;
    live.chooseTab(tab);
    if (warehouse) live.chooseWarehouse(warehouse);
    else if (city) live.chooseCity(city);
  }, [latest]);
}

interface PrefillTargets {
  setPhone: (f: (v: string) => string) => void;
  setPrefilled: (v: boolean) => void;
}

/**
 * Fills the recipient, the phone and the delivery from the customer's latest order, once, and never over
 * their input: tab, city and point by ref (the point is looked up in its city's list), the courier address.
 */
export function useLastOrderPrefill(d: DeliveryDraftState, target: PrefillTargets, enabled: boolean) {
  const lastOrder = useQuery({
    queryKey: meKeys.lastOrder,
    enabled,
    staleTime: Infinity,
    queryFn: async (): Promise<NpOrderDetail | null> => {
      const list = await api.orders();
      const latest = [...list].sort((a, b) => b.createdAt.localeCompare(a.createdAt))[0];
      return latest ? api.order(latest.id) : null;
    },
  });

  const prefillDone = useRef(false);
  const latest = useLatest({ d, target });
  useEffect(() => {
    const o = lastOrder.data;
    const { d: live, target: out } = latest.current;
    if (!o || prefillDone.current) return;
    prefillDone.current = true;
    if (o.phone) out.setPhone((v) => v || o.phone);
    if (o.phone || o.customerName) out.setPrefilled(true);
    live.applyLastOrder(o, false);
  }, [lastOrder.data, latest]);
}

/**
 * Payment options for `total` and the delivery `tab`, and the chosen one (rules: @shop/customer/checkout/payment-choice).
 * A prepayment option is hidden when the whole order costs no more than the prepayment; «оплата при отриманні» is
 * offered only where the server allows it and is never switched to silently. `dueNow` is for the button and the
 * summary; the server answers with the same amountDueMinor.
 *
 * `guest` (not signed in): online only, in full or a prepayment. A single option is chosen at once.
 * `fullOnly`: the server has refused a prepayment for the typed phone number; its message at the button explains
 * the change, so the note about delivery or total (`switched`) is dropped, also for the next number.
 */
export function usePaymentChoice(total: number, tab: DeliveryTab, guest: boolean, fullOnly = false) {
  const { locale } = useI18n();
  const query = useQuery({ queryKey: siteCheckoutKeys.paymentOptions(locale), queryFn: () => api.checkout.paymentOptions() });
  const flagged = useOnlinePaymentOnly(api.checkout, !guest);
  const offered = guest ? query.data?.filter((o) => !isOnDelivery(o)) : query.data;
  const pay = useChosenPayment(offered, total, flagged || fullOnly, tab);
  if (guest && !pay.chosenId && pay.options.length === 1) pay.choose(pay.options[0].id);
  if (fullOnly && pay.switched && pay.chosenId) pay.choose(pay.chosenId);
  const status: "loading" | "error" | "ready" = query.isLoading ? "loading" : query.isError ? "error" : "ready";
  return { ...pay, status, noneForDelivery: !!query.data?.length && pay.options.length === 0 };
}

/**
 * Money of the order: the promo preview, the gift tier reached on the total after the promo (the case,
 * the default, or the tier's guaranteed discount — counted like the server does), and the final total.
 * `gifts` false (ordering without signing in): there is nowhere to open a gift, so none is promised.
 */
export function useCheckoutTotals(promoCode: string, subtotal: number, gifts: boolean) {
  const promo = usePromoPreview(promoCode, subtotal);
  const discount = promo.discount;
  const baseTotal = Math.max(0, subtotal - discount);
  const giftNow = giftProgress(useGift(gifts), baseTotal);
  const gift = gifts && giftNow?.reached ? giftNow : null;
  const [giftChoice, setGiftChoice] = useState<GiftChoice>("CASE");
  const giftTier = gift?.kind === "CASE" ? gift.tier : null;
  const giftDiscount = giftChoice === "DISCOUNT" ? guaranteedDiscountMinor(giftTier, baseTotal) : 0;
  return {
    promo,
    promoValid: promo.data?.valid === true,
    discount,
    baseTotal,
    gift,
    giftTier,
    giftChoice,
    setGiftChoice,
    giftDiscount,
    total: baseTotal - giftDiscount,
  };
}
