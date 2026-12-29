"use client";

/** Hooks of a guest's order page: is the order open in this browser, the letter's token, the letters themselves. */
import { useQuery, useQueryClient } from "@tanstack/react-query";
import { useRouter } from "next/navigation";
import { useEffect, useState } from "react";
import { needsTopUp } from "@shop/core/orders";
import type { GuestContact } from "@shop/core/types";
import { orderKeys } from "@shop/customer/order/keys";
import { useApiMutation } from "@shop/ui/mutation";
import { useI18n } from "@/i18n/context";
import { useGuestT } from "@/i18n/guest-order";
import { ApiError } from "@/lib/api";
import { guestApi } from "@/lib/guest-api";
import { useOrderAccess } from "@/lib/order-access";
import { orderPath } from "@/lib/order-paths";
import { forgetLinkToken, takeLinkToken } from "./model/link-token";

const contactKey = (id: string) => ["guest-order", id, "contact"] as const;

/** The letter goes out within a minute; look at it more often while it is on its way. */
const LETTER_CHECK_MS = 5_000;

const isClient = (e: unknown) => e instanceof ApiError && e.status >= 400 && e.status < 500;

/**
 * The same query as the order screen's, asked before it: "closed" — this browser has not opened the order (or the
 * link was replaced), "linked" — it has moved to an account, anything else is shown by the order screen itself.
 */
export function useGuestOrderGate(id: string): "loading" | "closed" | "linked" | "ready" {
  const { locale } = useI18n();
  const { api } = useOrderAccess();
  const { isLoading, error } = useQuery({
    queryKey: orderKeys.detail(id, locale),
    queryFn: () => api.get(id),
    retry: (count, e) => !isClient(e) && count < 1,
  });
  if (isLoading) return "loading";
  if (!(error instanceof ApiError)) return "ready";
  if (error.code === "GUEST_SESSION_REQUIRED") return "closed";
  return error.code === "GUEST_ORDER_LINKED" ? "linked" : "ready";
}

/** The token from the address or this tab; undefined — not looked yet (the server does not see the fragment). */
export function useLinkToken(id: string): string | null | undefined {
  const [token, setToken] = useState<string | null>();
  useEffect(() => {
    const read = () => setToken(takeLinkToken(id));
    read();
    // The link of the letter pasted into the address bar of this very page: only the fragment changes.
    window.addEventListener("hashchange", read);
    return () => window.removeEventListener("hashchange", read);
  }, [id]);
  return token;
}

/** The last digits of the phone: right — the order opens in this browser. The screen shows the error itself. */
export function useEnterOrder(id: string, token: string) {
  const { locale } = useI18n();
  const qc = useQueryClient();
  return useApiMutation<void, string>({
    mutationFn: (phoneEnd) => guestApi.enter(id, token, phoneEnd),
    toastOnError: false,
    onSuccess: async () => {
      forgetLinkToken(id);
      await qc.resetQueries({ queryKey: orderKeys.detail(id, locale) });
    },
  });
}

/** The order can move once it is paid, and the payment arrives while the page is open: ask again then. */
export function useContactAfterPayment(id: string): void {
  const { locale } = useI18n();
  const { api } = useOrderAccess();
  const qc = useQueryClient();
  const { data: settled } = useQuery({
    queryKey: orderKeys.detail(id, locale),
    queryFn: () => api.get(id),
    select: (o) => o.paid && !needsTopUp(o),
  });
  useEffect(() => {
    if (settled && !qc.getQueryData<GuestContact>(contactKey(id))?.addToAccount) {
      void qc.invalidateQueries({ queryKey: contactKey(id) });
    }
  }, [settled, id, qc]);
}

export function useGuestContact(id: string) {
  return useQuery({
    queryKey: contactKey(id),
    queryFn: () => guestApi.contact(id),
    refetchInterval: (q) => (q.state.data?.letterStatus === "PENDING" ? LETTER_CHECK_MS : false),
  });
}

/** The order goes to the signed-in account; from then on it opens there. The panel shows the error itself. */
export function useAddToAccount(id: string) {
  const { href } = useI18n();
  const router = useRouter();
  const qc = useQueryClient();
  return useApiMutation<void>({
    mutationFn: () => guestApi.addToAccount(id),
    toastOnError: false,
    onSuccess: async () => {
      router.replace(href(orderPath(id)));
      await qc.invalidateQueries({ queryKey: orderKeys.list(), exact: true });
    },
  });
}

/** Send the link again / to another address; both answer with the new state of the letters. */
export function useLetterActions(id: string, onChanged: () => void) {
  const t = useGuestT();
  const qc = useQueryClient();
  const put = (c: GuestContact): void => {
    qc.setQueryData(contactKey(id), c);
  };
  const errorFallback = t("guest.letter.error");
  const again = useApiMutation<GuestContact>({
    mutationFn: () => guestApi.sendLetter(id),
    success: t("guest.letter.queued"),
    errorFallback,
    onSuccess: put,
  });
  const change = useApiMutation<GuestContact, string>({
    mutationFn: (email) => guestApi.correctEmail(id, email),
    success: t("guest.letter.queued"),
    errorFallback,
    onSuccess: (c) => {
      put(c);
      onChanged();
    },
  });
  return { again, change };
}
