"use client";

/**
 * State of the site checkout: recipient and phone, delivery (checkout v2 tabs, point, courier), payment, money,
 * the «≈ N ₴» estimate and the order request. The form (CheckoutForm) only lays it out.
 *
 * Order creation is exactly the Mini App's: POST /api/orders with an Idempotency-Key per attempt, the promo code
 * sent ONLY when the server has just confirmed it, PROMO_REJECTED handled by dropping the code.
 *
 * `guest` — ordering without signing in: an e-mail on top, a branch or a parcel locker, payment online (in full or a prepayment),
 * no promo code and no gifts, its own endpoint. Null for a signed-in customer.
 */
import { useRouter } from "next/navigation";
import { useState } from "react";
import { isValidPhone } from "@shop/core/phone";
import type { GuestOffer } from "@shop/core/types";
import { isEmail } from "@shop/customer/checkout/email";
import { usePlaceOrder } from "@shop/customer/checkout/use-place-order";
import { deliveryOk as isDeliveryOk } from "@shop/customer/delivery/draft";
import { estimateRequestOf } from "@shop/customer/delivery/estimate";
import { recipientOk as isRecipientOk } from "@shop/customer/delivery/recipient";
import { useDeliveryDraft } from "@shop/customer/delivery/use-delivery-draft";
import { useDeliveryEstimate, useNpConfig } from "@shop/customer/delivery/use-np-delivery";
import { orderCreatedHref } from "@/features/payment";
import { useI18n } from "@/i18n/context";
import { useGuestT } from "@/i18n/guest-order";
import { trackOrderCreated } from "@/lib/analytics";
import { api } from "@/lib/api";
import { guestOrderPath, orderPath } from "@/lib/order-paths";
import { webPlatform } from "@/lib/platform";
import { cartAfterOrder, flushCart, useCart, useCartSubtotal, useCartValidation } from "@/features/cart";
import { checkoutLoginPath } from "../model/entry";
import { keepFormDraft } from "../model/form-draft";
import { guestTabs, overGuestLimit } from "../model/guest-rules";
import { firstInvalidSection } from "../model/sections";
import { useCheckoutTotals, useLastOrderPrefill, usePaymentChoice, useRestoredForm } from "../queries";
import { useGuestPlacement } from "./use-guest-placement";

export function useCheckoutForm(guest: GuestOffer | null, onPlaced: (orderId: string) => void) {
  const { t, href } = useI18n();
  const guestT = useGuestT();
  const router = useRouter();
  const lines = useCart((s) => s.lines);
  const cartPromo = useCart((s) => s.promoCode);
  const promoCode = guest ? "" : cartPromo;
  const setPromoCode = useCart((s) => s.setPromoCode);
  const subtotal = useCartSubtotal();
  const currency = lines[0]?.currency ?? "UAH";
  useCartValidation(true);

  const [phone, setPhone] = useState("");
  const npConfig = useNpConfig(api.checkout);
  // Tab, recipient, city, point, courier address — @shop/customer/delivery/use-delivery-draft (same as the Mini App).
  const tabs = guest ? guestTabs(npConfig.tabs) : npConfig.tabs;
  const d = useDeliveryDraft(api.checkout, tabs);
  const [email, setEmail] = useState("");
  const [comment, setComment] = useState("");
  const [touched, setTouched] = useState(false);
  const [prefilled, setPrefilled] = useState(false);
  useRestoredForm(d, { setPhone, setComment });
  useLastOrderPrefill(d, { setPhone, setPrefilled }, !guest);

  const totals = useCheckoutTotals(promoCode, subtotal, !guest);
  const { total } = totals;
  const guestOrder = useGuestPlacement(email, phone);
  const pay = usePaymentChoice(total, d.tab, !!guest, guestOrder.fullOnly);
  const orderable = lines.filter((l) => l.stock > 0);
  const estimate = useDeliveryEstimate(api.checkout, estimateRequestOf(d.draft, orderable, total, pay.payOnDelivery), npConfig.estimateEnabled);

  const recipientOk = isRecipientOk(d.recipient, d.draft.tab === "PICKUP");
  const phoneOk = isValidPhone(phone);
  const deliveryOk = isDeliveryOk(d.draft);
  const paymentOk = !!pay.chosen;
  const hasProblems = lines.some((l) => l.stock <= 0);
  const emailOk = !guest || isEmail(email);
  const tooMany = !!guest && overGuestLimit(orderable, guest);
  const formOk = recipientOk && phoneOk && emailOk && deliveryOk && paymentOk && !hasProblems && !tooMany && subtotal > 0;

  // The scenario is shared with the Mini App; the site's own: cart store, analytics, the way to the order page.
  const place = usePlaceOrder(
    {
      api: guest ? guestOrder : api.checkout,
      platform: webPlatform,
      t,
      beforePlace: flushCart,
      dropPromo: () => setPromoCode(""),
      onPlaced(created, orderedKeys) {
        trackOrderCreated(created.orderId);
        cartAfterOrder(orderedKeys);
        onPlaced(created.orderId);
        const orderPage = href((guest ? guestOrderPath : orderPath)(created.orderId));
        // Something to pay: the order page shows the "order created" step — amount, countdown,
        // «Оплатити» and «Скасувати». Nothing opens by itself. Pay on delivery: 0 now, straight to the order.
        router.push(created.amountDueMinor > 0 ? orderCreatedHref(orderPage) : orderPage);
      },
    },
    {
      lines: orderable,
      phone,
      comment,
      promoCode,
      promoValid: totals.promoValid,
      draft: d.draft,
      payment: pay.chosen,
      estimate: estimate.estimate,
      giftTier: totals.giftTier,
      giftDiscount: totals.giftDiscount,
    },
  );

  function problemText(): string {
    if (hasProblems) return t("cart.hasProblems");
    if (guest && tooMany) return guestT("guest.limit", { perProduct: guest.maxPerProduct, units: guest.maxUnits });
    return t("checkout.fixErrors");
  }

  /** Off to sign in and back here: the cart is merged by the sign-in, the typed fields wait in this tab. */
  function signIn() {
    keepFormDraft({ phone, comment, delivery: d.draft });
    router.push(checkoutLoginPath(href));
  }

  function submit() {
    setTouched(true);
    if (!formOk) {
      place.setSubmitError(problemText());
      const section = firstInvalidSection({ nameOk: recipientOk && emailOk, phoneOk, deliveryOk });
      document.getElementById(section)?.scrollIntoView({ behavior: "smooth", block: "start" });
      return;
    }
    void place.submit();
  }

  return {
    lines,
    currency,
    subtotal,
    promoCode,
    setPromoCode,
    phone,
    setPhone,
    comment,
    setComment,
    email,
    setEmail,
    emailOk,
    signIn,
    touched,
    prefilled,
    d,
    tabs,
    totals,
    pay,
    estimate,
    paymentOk,
    phoneOk,
    place,
    submit,
  };
}
