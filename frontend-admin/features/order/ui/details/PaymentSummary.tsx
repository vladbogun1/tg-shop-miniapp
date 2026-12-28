"use client";

/** «Оплата» — способ и «Получено · Наложка · Возвращено» (наложка или наличные при выдаче красные, пока их надо собрать). Счета monobank — ниже, в OnlinePaymentBlock. */
import { CreditCard, Wallet } from "lucide-react";
import { money } from "@/lib/money";
import { cn } from "@/lib/cn";
import { Badge } from "@/components/ui/Badge";
import { OrderSellerRow } from "@/features/seller";
import type { AdminOrderDetail } from "../../api";
import { codMinor } from "../../model/status";
import { Row, Section } from "./section";

export function PaymentSummary({ order, onChanged }: { order: AdminOrderDetail; onChanged: () => void }) {
  const cod = codMinor(order);
  const refunded = order.refundedMinor ?? 0;
  const atPickup = order.deliveryMethod === "PICKUP" && !!order.paymentOnDelivery;
  const unsent = (order.status === "NEW" || order.status === "APPROVED") && !order.trackingNumber && !order.admin?.archivedAt;
  return (
    <Section title="Оплата">
      <div className="flex flex-col gap-2">
        {order.paymentOptionTitle && (
          <Row icon={<CreditCard className="h-4 w-4" />}>
            <span className="min-w-0">{order.paymentOptionTitle}</span>
            {order.paymentOnDelivery && (
              <Badge tone="warn" className="ml-auto shrink-0">
                при получении
              </Badge>
            )}
          </Row>
        )}
        <Row icon={<Wallet className="h-4 w-4" />}>
          <span className="min-w-0">
            Получено <b className="font-semibold">{money(order.receivedMinor, order.currency)}</b>
            {(order.deliveryMethod === "NOVA_POSHTA" || atPickup) && (
              <>
                {" · "}
                {atPickup ? "Наличными при выдаче" : "Наложка"}{" "}
                <b className={cn("font-semibold", cod > 0 ? "text-[var(--danger-ink)]" : "text-[var(--ok)]")}>
                  {money(cod, order.currency)}
                </b>
              </>
            )}
            {refunded > 0 && (
              <>
                {" · "}Возвращено <b className="font-semibold">{money(refunded, order.currency)}</b>
              </>
            )}
          </span>
        </Row>
        {order.admin && (
          <OrderSellerRow orderId={order.id} sellerId={order.admin.sellerId} sellerName={order.admin.sellerName} editable={unsent} onChanged={onChanged} />
        )}
      </div>
    </Section>
  );
}
