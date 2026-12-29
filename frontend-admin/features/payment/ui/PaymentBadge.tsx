"use client";

/**
 * Payment status badge.
 *
 * Payment is online only (monobank): PAID / PARTIAL (prepayment online, the rest cash on delivery)
 * come from what actually arrived; AWAITING = the customer still has to pay before `paymentDueAt`
 * (24 h, then the order is cancelled automatically) — with the time left when `showTimeLeft`.
 */
import { Check, Clock, Wallet } from "lucide-react";
import { PAYMENT_STATE_LABEL, paymentState } from "@shop/core/orders";
import { type OrderStatus } from "@shop/core/types";
import { Badge } from "@/components/ui/Badge";
import { isOverdue, timeLeft } from "../model/online-payment";

export interface PaymentLike {
  paid: boolean;
  status?: OrderStatus;
  totalMinor?: number;
  receivedMinor?: number;
  /** Refused at the branch (partial pickup): not a shortfall. */
  uncollectedMinor?: number;
  amountDueMinor?: number;
  paymentDueAt?: string | null;
  /** Админ отложил оплату: синий «Отложен» вместо «Ждёт оплаты». */
  paymentPostponed?: boolean;
}

export function PaymentBadge({
  order,
  icon = true,
  showTimeLeft = false,
}: {
  order: PaymentLike;
  icon?: boolean;
  /** Append «· 5 ч» (or «· просрочено») to «Ждёт оплаты». */
  showTimeLeft?: boolean;
}) {
  const state = paymentState(order);
  if (state === "PAID") {
    return (
      <Badge tone="ok">
        {icon && <Check className="h-3 w-3" strokeWidth={3} />}
        {PAYMENT_STATE_LABEL.PAID}
      </Badge>
    );
  }
  if (state === "PARTIAL") {
    return (
      <Badge tone="warn">
        {icon && <Wallet className="h-3 w-3" />}
        {PAYMENT_STATE_LABEL.PARTIAL}
      </Badge>
    );
  }
  if (state === "AWAITING") {
    return <AwaitingBadge due={order.paymentDueAt as string} postponed={!!order.paymentPostponed} icon={icon} showTimeLeft={showTimeLeft} />;
  }
  return (
    <Badge tone="neutral">
      {icon && <Wallet className="h-3 w-3" />}
      {PAYMENT_STATE_LABEL.UNPAID}
    </Badge>
  );
}

function AwaitingBadge({ due, postponed, icon, showTimeLeft }: { due: string; postponed: boolean; icon: boolean; showTimeLeft: boolean }) {
  const overdue = isOverdue(due);
  return (
    <Badge tone={overdue ? "danger" : postponed ? "info" : "warn"}>
      {icon && <Clock className="h-3 w-3" strokeWidth={3} />}
      {postponed ? "Отложен" : PAYMENT_STATE_LABEL.AWAITING}
      {showTimeLeft && timeSuffix(due, overdue)}
    </Badge>
  );
}

/** « · просрочено» или « · 5 ч» (нет остатка — ничего). */
function timeSuffix(due: string, overdue: boolean): string | null {
  if (overdue) return " · просрочено";
  const left = timeLeft(due);
  return left ? ` · ${left}` : null;
}
