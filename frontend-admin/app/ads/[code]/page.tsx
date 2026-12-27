"use client";

import { useParams } from "next/navigation";
import { AdLinkScreen } from "@/features/marketing";
import { OrderDrawer } from "@/features/order";

export default function AdLinkPage() {
  const { code } = useParams<{ code: string }>();
  return <AdLinkScreen key={code} code={code} renderOrderDrawer={(orderId, onClose) => <OrderDrawer orderId={orderId} onClose={onClose} />} />;
}
