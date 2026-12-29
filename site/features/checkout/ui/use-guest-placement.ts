"use client";

/**
 * The order request of a customer who is not signed in, and what its refusal teaches: from some phone numbers the
 * server takes no prepayment (GUEST_FULL_PAYMENT_ONLY). `fullOnly` holds while that number is typed; another number
 * brings the option back.
 */
import { useState } from "react";
import { phoneE164 } from "@shop/core/phone";
import type { CreateOrderResult } from "@shop/core/types";
import type { CreateOrderRequest } from "@shop/customer/checkout/api";
import { normalEmail } from "@shop/customer/checkout/email";
import { useI18n } from "@/i18n/context";
import { ApiError } from "@/lib/api";
import { guestApi } from "@/lib/guest-api";

export function useGuestPlacement(email: string, phone: string) {
  const { locale } = useI18n();
  const [refused, setRefused] = useState<string | null>(null);
  const number = phoneE164(phone);

  async function createOrder(order: CreateOrderRequest, key: string): Promise<CreateOrderResult> {
    try {
      return await guestApi.place({ email: normalEmail(email), locale, order }, key);
    } catch (e) {
      if (e instanceof ApiError && e.code === "GUEST_FULL_PAYMENT_ONLY") setRefused(number);
      throw e;
    }
  }

  return { createOrder, fullOnly: refused !== null && refused === number };
}
