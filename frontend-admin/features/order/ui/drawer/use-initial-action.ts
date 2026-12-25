"use client";

/**
 * initialAction: запоминаем, для какого заказа его просили, и выполняем, когда заказ загрузился —
 * «payment» прокручивает к «Онлайн-оплате», «return» открывает мастер возврата, «received» — «Посылка вернулась»,
 * «back:<причина>» — «Отклонить» с причиной и «посылка едет назад» (только пока заказ «Отправлен»).
 */
import { useEffect, useRef, useState } from "react";
import type { AdminOrderDetail } from "../../api";
import { receivedAllowed } from "../../model/drawer-rules";
import type { RejectReasonCode } from "../../model/status";
import type { ModalName, TabName } from "./use-drawer-modals";

export type InitialAction = "payment" | "return" | "received" | "back:REFUSED_AT_POST" | "back:NO_RESPONSE";

const MODAL_ACTIONS: (InitialAction | undefined)[] = ["return", "received", "back:REFUSED_AT_POST", "back:NO_RESPONSE"];

const SCROLL_DELAY_MS = 120;

export function useInitialAction(args: {
  orderId: string | null;
  order: AdminOrderDetail | undefined;
  initialAction: InitialAction | undefined;
  tab: TabName;
  show: (name: ModalName) => void;
  requestBack: (code: RejectReasonCode) => void;
}) {
  const { orderId, order, initialAction, tab, show, requestBack } = args;
  // Якорь — callback-ref на состоянии: попадает в обработчики как функция, а не как объект ref.
  const [paymentEl, attachPayment] = useState<HTMLElement | null>(null);
  // «Уже выполнено» для пары (заказ, действие): ref, не состояние — выполнение не должно перерисовывать экран.
  // Пока действие не задано, пометка сбрасывается, поэтому A → (нет) → A сработает снова, как раньше.
  const done = useRef<string | null>(null);
  const wantKey = orderId && initialAction ? `${orderId}:${initialAction}` : null;

  useEffect(() => {
    if (!wantKey) done.current = null;
  }, [wantKey]);

  useEffect(() => {
    if (!orderId || !order || !initialAction || done.current === wantKey || !MODAL_ACTIONS.includes(initialAction)) return;
    if (order.id !== orderId) return;
    done.current = wantKey;
    if (initialAction === "return") show("return");
    else if (initialAction === "received" && receivedAllowed(order)) show("received");
    else if (initialAction.startsWith("back:") && order.status === "SHIPPED") {
      requestBack(initialAction.slice("back:".length) as RejectReasonCode);
    }
  }, [wantKey, order, orderId, initialAction, show, requestBack]);

  useEffect(() => {
    if (initialAction !== "payment" || !orderId || !order || done.current === wantKey) return;
    if (tab !== "details" || !paymentEl) return;
    // После отрисовки деталей (секция монтируется вместе с заказом). Пометка «выполнено» — в самом таймере:
    // если зависимости сменились раньше, cleanup снимет таймер и эффект запланирует его заново.
    const t = window.setTimeout(() => {
      done.current = wantKey;
      paymentEl.scrollIntoView({ behavior: "smooth", block: "start" });
    }, SCROLL_DELAY_MS);
    return () => window.clearTimeout(t);
  }, [wantKey, initialAction, order, orderId, tab, paymentEl]);
  return attachPayment;
}
