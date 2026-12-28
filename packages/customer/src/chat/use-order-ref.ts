"use client";

import { useQuery } from "@tanstack/react-query";
import { findOrderByShort } from "@shop/core/chat-text";
import type { OrderSummary } from "@shop/core/types";
import { orderKeys } from "../order/keys";

/**
 * Свой заказ по началу номера из сообщения; null — нет такого, несколько похожих или список ещё грузится.
 * Хук живёт в компоненте ссылки, поэтому список заказов спрашивают, только когда номер в тексте есть.
 */
export function useOrderRef(short: string, fetchOrders: () => Promise<OrderSummary[]>): string | null {
  const { data } = useQuery({ queryKey: orderKeys.list(), queryFn: fetchOrders });
  return findOrderByShort(data, short)?.id ?? null;
}
