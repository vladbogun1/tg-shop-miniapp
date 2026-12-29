"use client";

/**
 * Hooks of the order's payment block. When the monobank modal closes after a payment, or the customer
 * comes back from the new-tab fallback page with `?payment=return`, the webhook may lag, so the page
 * asks POST .../payment/refresh every 3 s for up to a minute (`usePaymentCheck`).
 */
import { orderKeys } from "@shop/customer/order/keys";
import { useQueryClient } from "@tanstack/react-query";
import { useRouter, useSearchParams } from "next/navigation";
import { useEffect, useRef, useState } from "react";
import { useStateFrom } from "@shop/ui/use-state-from";
import { needsTopUp } from "@shop/core/orders";
import { IN_FLIGHT, POLL_EVERY_MS, POLL_FOR_MS } from "@shop/customer/payment/model";
import { type OrderDetail } from "@shop/core/types";
import { nowMs } from "@shop/core/time";
import { useI18n } from "@/i18n/context";
import { useOrderAccess } from "@/lib/order-access";
import { FINAL_PAYMENT_STATUSES, GIVE_UP_UNPAID_MS } from "./model/helpers";

/**
 * Back from a page the browser left (the checkout, the order page) via its Back button: the page
 * comes out of the bfcache exactly as it was left. `onRestore` puts it right.
 */
export function usePageRestore(onRestore: () => void): void {
  const cb = useRef(onRestore);
  useEffect(() => {
    cb.current = onRestore;
  });
  useEffect(() => {
    const onShow = (e: PageTransitionEvent) => {
      if (e.persisted) cb.current();
    };
    window.addEventListener("pageshow", onShow);
    return () => window.removeEventListener("pageshow", onShow);
  }, []);
}

/** Current time, ticking every second while `active`. */
export function useNow(active: boolean): number {
  const [now, setNow] = useState(() => nowMs());
  useEffect(() => {
    if (!active) return;
    const id = window.setInterval(() => setNow(nowMs()), 1000);
    return () => window.clearInterval(id);
  }, [active]);
  return now;
}

/** Paid while this page was open: scroll to the top, where «Оплачено» now sits (past the modal's exit). */
export function useScrollTopWhenPaid(paid: boolean): void {
  const wasPaid = useRef(paid);
  useEffect(() => {
    if (paid && !wasPaid.current) {
      window.setTimeout(() => window.scrollTo({ top: 0, behavior: "smooth" }), 350);
    }
    wasPaid.current = paid;
  }, [paid]);
}

/**
 * Checking the payment status after the customer came back from the bank (or it said a payment is in
 * progress). `modalOpen`: while the form is open the modal polls on its own. `apply` puts a fresh
 * order into the query cache.
 */
export function usePaymentCheck(order: OrderDetail, modalOpen: boolean) {
  const { href, locale } = useI18n();
  const { api, page } = useOrderAccess();
  const router = useRouter();
  const qc = useQueryClient();
  // The address is read when the order screen mounts (it mounts after the order is loaded, never on the server) and when the order changes.
  /** `?payment=return` was in the address bar when the order opened. */
  // Адрес — из маршрутизатора: при переходе внутри приложения window.location в момент рендера ещё старый.
  const fromBank = useSearchParams().get("payment") === "return";
  const [returnParam] = useStateFrom(order.id, () => fromBank);
  /** Came back from monobank (or it said a payment is in progress): check the status. */
  const [returning, setReturning] = useStateFrom(order.id, () => fromBank);
  /** Polling ran out while the bank was still processing. */
  const [stalled, setStalled] = useState(false);

  const inFlight = IN_FLIGHT.includes(order.payment.status);
  const shouldCheck =
    (!order.paid || needsTopUp(order)) && order.status !== "REJECTED" && (returning || inFlight) && !stalled && !modalOpen;

  // The latest order setter, without restarting the polling loop on every render.
  const apply = useRef<(d: OrderDetail) => void>(() => {});
  useEffect(() => {
    apply.current = (d) => {
      qc.setQueryData(orderKeys.detail(order.id, locale), d);
      void qc.invalidateQueries({ queryKey: orderKeys.list(), exact: true });
    };
  });

  useEffect(() => {
    if (!shouldCheck) return;
    let cancelled = false;
    let timer = 0;
    const started = nowMs();
    const tick = async () => {
      let d: OrderDetail | null = null;
      try {
        d = await api.refreshPayment(order.id);
      } catch {
        /* throttled or offline — the next tick tries again */
      }
      if (cancelled) return;
      if (d) apply.current(d);
      const elapsed = nowMs() - started;
      const settled = !!d && isSettled(d, elapsed);
      if (settled || elapsed >= POLL_FOR_MS) {
        setReturning(false);
        if (!settled) setStalled(true);
        return;
      }
      timer = window.setTimeout(tick, POLL_EVERY_MS);
    };
    void tick();
    return () => {
      cancelled = true;
      window.clearTimeout(timer);
    };
  }, [shouldCheck, order.id, setReturning, api]);

  // Done checking: drop `?payment=return`, so a reload does not start it again (once per order).
  if (returnParam && !shouldCheck && returning) setReturning(false);
  const dropped = useRef<string | null>(null);
  useEffect(() => {
    if (!returnParam || shouldCheck || dropped.current === order.id) return;
    dropped.current = order.id;
    router.replace(href(page(order.id)), { scroll: false });
  }, [returnParam, shouldCheck, router, href, page, order.id]);

  return { inFlight, shouldCheck, stalled, setStalled, setReturning, apply };
}

function isSettled(d: OrderDetail, elapsed: number): boolean {
  const s = d.payment.status;
  if ((d.paid && !needsTopUp(d)) || d.status === "REJECTED") return true;
  if (s !== undefined && FINAL_PAYMENT_STATUSES.has(s)) return true;
  return (s === "created" || s === "none") && elapsed >= GIVE_UP_UNPAID_MS;
}
