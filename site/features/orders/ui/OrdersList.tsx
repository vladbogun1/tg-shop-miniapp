"use client";

/** Orders list — status chips, payment state, totals, unread chat badge. */
import { orderKeys } from "@shop/customer/order/keys";
import { useQuery } from "@tanstack/react-query";
import { ChevronRight, MessageCircle, PackageOpen } from "lucide-react";
import Link from "next/link";
import { onDeliveryUnpaid, payableMinor, paymentState } from "@shop/core/orders";
import { shortOrderId } from "@shop/core/format";
import { type OrderSummary } from "@shop/core/types";
import { Button, StatusChip } from "@shop/ui/primitives";
import { useI18n } from "@/i18n/context";
import { api } from "@/lib/api";
import { useFmt } from "@/lib/use-fmt";
import { AddGuestOrder } from "./AddGuestOrder";
import { ParcelStage } from "./ParcelChip";
import { PaymentBadge } from "./PaymentBadge";

export function OrdersList() {
  const { t } = useI18n();
  const { data, isLoading, isError, refetch } = useQuery({
    queryKey: orderKeys.list(),
    queryFn: () => api.orders(),
  });
  const orders = (data ?? []).slice().sort((a, b) => b.createdAt.localeCompare(a.createdAt));

  if (isLoading) {
    return (
      <div className="flex flex-col gap-3">
        {[0, 1, 2].map((i) => (
          <div key={i} className="shimmer h-24" />
        ))}
      </div>
    );
  }
  if (isError) {
    return (
      <div className="nb flex flex-col items-start gap-3 p-6">
        <p className="text-[15px] font-semibold text-[var(--danger)]">{t("account.orders.error")}</p>
        <Button variant="accent" size="sm" onClick={() => void refetch()}>
          {t("common.retry")}
        </Button>
      </div>
    );
  }
  return (
    <div className="flex flex-col gap-4">
      {orders.length === 0 ? <NoOrders /> : <Rows orders={orders} />}
      <AddGuestOrder />
    </div>
  );
}

function NoOrders() {
  const { t, href } = useI18n();
  return (
      <div className="nb hud-frame flex flex-col items-center gap-3 px-6 py-14 text-center">
        <PackageOpen className="h-10 w-10 text-[var(--accent)]" strokeWidth={1.75} />
        <p className="font-display text-[18px] font-extrabold uppercase tracking-[.02em] text-[var(--ink)]">{t("account.orders.empty.title")}</p>
        <p className="text-[14px] font-medium text-[var(--muted)]">{t("account.orders.empty.text")}</p>
        <Link href={href("/catalog")} className="nb-accent nb-press tap nb-up mt-2 px-5 py-3 text-[14px]">
          {t("common.toCatalog")}
        </Link>
      </div>
  );
}

function Rows({ orders }: { orders: OrderSummary[] }) {
  return (
    <ul className="flex flex-col gap-3">
      {orders.map((o) => (
        <OrderRow key={o.id} order={o} />
      ))}
    </ul>
  );
}

function OrderRow({ order }: { order: OrderSummary }) {
  const { t, href } = useI18n();
  const fmt = useFmt();
  return (
    <li>
      <Link
        href={href(`/account/orders/${order.id}`)}
        className="nb nb-hover flex flex-wrap items-center gap-x-5 gap-y-3 p-4 sm:flex-nowrap"
      >
        <div className="min-w-0 flex-1">
          <div className="flex flex-wrap items-center gap-2">
            <span className="font-display text-[16px] font-bold tracking-[.02em] text-[var(--ink)]">
              {t("account.orders.number", { id: shortOrderId(order.id) })}
            </span>
            <StatusChip status={order.status} label={t(`status.${order.status}`)} />
            {!onDeliveryUnpaid(order) && <PaymentBadge state={paymentState(order)} />}
            <ParcelStage order={order} />
            {order.giftCaseStatus === "SEALED" && order.status !== "REJECTED" &&
              (order.giftCaseOpenable ? (
                <span className="rounded-full border border-[color-mix(in_srgb,var(--accent)_55%,transparent)] bg-[var(--accent-soft)] px-2.5 py-0.5 font-display text-[11px] font-bold uppercase tracking-[.06em] text-[var(--accent-hi)] shadow-[0_0_12px_rgba(255,106,0,.35)]">
                  {t("case.waiting")}
                </span>
              ) : (
                <span className="rounded-full border border-[var(--line)] bg-[var(--surface-2)] px-2.5 py-0.5 font-display text-[11px] font-bold uppercase tracking-[.06em] text-[var(--muted)]">
                  {t("case.waitingPay")}
                </span>
              ))}
          </div>
          <p className="mt-1 text-[13px] text-[var(--muted)]">
            {fmt.date(order.createdAt)} · {t("account.orders.items", { n: order.itemsCount })}
          </p>
        </div>
        {order.unreadCount > 0 && (
          <span className="flex items-center gap-1.5 rounded-full bg-[var(--accent)] px-2.5 py-1 font-display text-[12px] font-bold text-[var(--accent-ink)]">
            <MessageCircle className="h-3.5 w-3.5" strokeWidth={2.5} />
            {t("account.orders.unread", { n: order.unreadCount })}
          </span>
        )}
        <span className="font-display text-[16px] font-bold tabular-nums text-[var(--accent)]">
          {fmt.money(payableMinor(order), order.currency)}
        </span>
        <ChevronRight className="hidden h-5 w-5 text-[var(--muted)] sm:block" strokeWidth={2.5} aria-hidden />
      </Link>
    </li>
  );
}
