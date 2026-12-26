"use client";

import { QUERY_PRESETS } from "@shop/core/query";
import { useApiMutation } from "@shop/ui/mutation";
import { useQuery } from "@tanstack/react-query";
import { productApi } from "@/features/product";
import { giftApi } from "@/features/gift";
import { orderApi, type AddItemBody, type RemoveItemBody, type ReplaceItemBody } from "../api";
import { orderKeys } from "../keys";

/** Каталог для подбора позиции: ручной заказ и «Добавить в заказ». Ключ общий с экраном товаров. */
export function useProductPickQuery(enabled: boolean) {
  return useQuery({
    queryKey: orderKeys.products(),
    queryFn: () => productApi.list(),
    enabled,
  });
}

/** Месячный лимит подарков покупателя заказа: предупреждаем, не блокируем. Каждый раз свежий. */
export function useGiftLimitQuery(orderId: string | null, enabled: boolean) {
  return useQuery({
    queryKey: orderKeys.giftLimit(orderId),
    queryFn: () => giftApi.limit(orderId as string),
    enabled: enabled && !!orderId,
    staleTime: QUERY_PRESETS.live.staleTime,
  });
}

/** Устаревает после смены состава, даже если окно закрыли, не дождавшись ответа: сам заказ, списки и остатки в подборе. */
function changedByItems(orderId: string | null) {
  return [
    orderKeys.detail(orderId as string),
    orderKeys.audit(orderId as string),
    orderKeys.board(),
    orderKeys.table(),
    orderKeys.dispatch(),
    orderKeys.inbox(),
    orderKeys.products(),
  ];
}

/** Добавить позицию в заказ (платную или подарок); склад резервирует сервер. */
export function useAddOrderItem(orderId: string | null) {
  return useApiMutation({
    mutationFn: (body: AddItemBody) => orderApi.addItem(orderId as string, body),
    invalidate: changedByItems(orderId),
    errorFallback: "Не удалось добавить",
    success: (_order, v) => (v.gift ? "Подарок добавлен 🎁" : "Товар добавлен в заказ"),
  });
}

/** «Заменить»: новый товар бронируется, старый возвращается на склад, одно сообщение покупателю. */
export function useReplaceOrderItem(orderId: string | null) {
  return useApiMutation({
    mutationFn: ({ itemId, body }: { itemId: number; body: ReplaceItemBody }) => orderApi.replaceItem(orderId as string, itemId, body),
    invalidate: changedByItems(orderId),
    errorFallback: "Не удалось заменить",
    success: () => "Товар заменён",
  });
}

export function useRemoveOrderItem(orderId: string | null) {
  return useApiMutation({
    mutationFn: ({ itemId, body }: { itemId: number; body: RemoveItemBody }) => orderApi.removeItem(orderId as string, itemId, body),
    invalidate: changedByItems(orderId),
    errorFallback: "Не удалось убрать",
    success: (_order, v) => (v.body.replacedByItemId ? "Отмечено как замена" : "Позиция убрана"),
  });
}
