"use client";

/**
 * «Чеки» on the order page: the fiscal checks of the sale / refunds (Вчасно.Каса through monobank)
 * and the bank's receipt for every paid invoice — GET /api/me/orders/{id}/receipts.
 *
 * Read lazily, only once money came in online. A fiscal check is issued a minute or two after the
 * payment, so while one is being issued (or a fresh payment has none listed yet) the list is read
 * again every 20 s, for at most five minutes (shared `receiptsPollMs`). Downloads are plain links:
 * `downloadUrl` is a short-lived signed same-origin URL that answers with `Content-Disposition:
 * attachment`; links are re-signed on every refetch, and the list is refetched on focus.
 */
import dynamic from "next/dynamic";
import { type OrderDetail } from "@shop/core/types";
import { useReceipts } from "@shop/customer/order/receipts";
import { withChunkStub } from "@shop/ui/chunk-stub";
import { useOrderAccess } from "@/lib/order-access";

// Loaded once there is a receipt to show: an unpaid order never needs it.
const ReceiptList = dynamic(() => withChunkStub(import("./ReceiptList").then((m) => m.ReceiptList)), { ssr: false });

export function OrderReceipts({ order }: { order: OrderDetail }) {
  const { api } = useOrderAccess();
  const { enabled, data } = useReceipts(order, api.receipts);
  if (!enabled || !data || data.length === 0) return null;
  return <ReceiptList list={data} currency={order.currency} />;
}
