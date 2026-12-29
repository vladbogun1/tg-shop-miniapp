"use client";

/** Заказ без входа (e-mail вместо Telegram): куда идут письма, что с последним, исправить адрес, прислать ссылку. */
import { useApiMutation } from "@shop/ui/mutation";
import { useQuery, useQueryClient } from "@tanstack/react-query";
import { orderApi, type GuestContact } from "../api";
import { orderKeys } from "../keys";

/** Письмо уходит в течение минуты — пока оно в очереди, смотрим чаще. */
const LETTER_CHECK_MS = 5_000;

export function useGuestContactQuery(orderId: string) {
  return useQuery({
    queryKey: orderKeys.guest(orderId),
    queryFn: () => orderApi.guestContact(orderId),
    refetchInterval: (q) => (q.state.data?.letterStatus === "PENDING" ? LETTER_CHECK_MS : false),
  });
}

export function useGuestEmailMutation(orderId: string, onSaved: () => void) {
  const saved = useContactSaved(orderId);
  return useApiMutation<GuestContact, string>({
    mutationFn: (email) => orderApi.guestEmail(orderId, email),
    success: "Почта изменена, новая ссылка отправляется",
    errorFallback: "Не удалось изменить почту",
    invalidate: [orderKeys.audit(orderId), orderKeys.inbox()],
    onSuccess: (c) => {
      saved(c);
      onSaved();
    },
  });
}

export function useGuestLetterMutation(orderId: string) {
  const saved = useContactSaved(orderId);
  return useApiMutation<GuestContact, { close: boolean }>({
    mutationFn: ({ close }) => orderApi.guestLetter(orderId, close),
    success: (_c, { close }) => (close ? "Старая ссылка закрыта, новая отправляется" : "Ссылка отправляется ещё раз"),
    errorFallback: "Не удалось отправить письмо",
    invalidate: [orderKeys.audit(orderId), orderKeys.inbox()],
    onSuccess: saved,
  });
}

function useContactSaved(orderId: string) {
  const qc = useQueryClient();
  return (c: GuestContact): void => {
    qc.setQueryData(orderKeys.guest(orderId), c);
  };
}
