/** Чат заказа: правила списка сообщений и черновик (без React). */
import { sessionStore } from "@shop/core/storage";
import type { OrderMessage } from "../api";

/** Новое сообщение в хвост, если такого id ещё нет (ответ POST и событие сокета приходят оба). */
export function appendMessage(prev: OrderMessage[] = [], msg: OrderMessage): OrderMessage[] {
  return prev.some((p) => p.id === msg.id) ? prev : [...prev, msg];
}

/** Старые страницы перед последней: без дублей с последней страницей. */
export function mergeOlder(latest: OrderMessage[], older: OrderMessage[]): OrderMessage[] {
  if (older.length === 0) return latest;
  const seen = new Set(latest.map((m) => m.id));
  return [...older.filter((m) => !seen.has(m.id)), ...latest];
}

/**
 * Сколько сообщений покупателя не прочитал текущий админ. У каждого админа своя отметка `lastReadId`; ответ любого
 * админа гасит всё, что было до него (то же правило на сервере — `ChatUnread`). Отметка ещё не загружена — 0.
 */
export function unreadFromCustomer(messages: OrderMessage[] | undefined, lastReadId: number | undefined): number {
  if (!messages || lastReadId === undefined) return 0;
  const seen = messages.reduce((id, m) => (m.senderType === "ADMIN" ? Math.max(id, m.id) : id), lastReadId);
  return messages.filter((m) => m.senderType === "CUSTOMER" && m.id > seen).length;
}

// ---- drafts -----------------------------------------------------------------
// The input used to live only in component state, so switching "Детали ↔ Чат" or closing the card
// threw the half-written reply away. Drafts are kept per order for the session.
const drafts = new Map<string, string>();
const draftKey = (orderId: string) => `tgshop_admin_chat_draft:${orderId}`;

export function loadDraft(orderId: string): string {
  if (drafts.has(orderId)) return drafts.get(orderId) ?? "";
  return sessionStore.getItem(draftKey(orderId)) ?? "";
}

/** Хранилище недоступно (приватный режим) — копия в памяти всё равно переживает переключение вкладок. */
export function saveDraft(orderId: string, text: string): void {
  drafts.set(orderId, text);
  if (text) sessionStore.setItem(draftKey(orderId), text);
  else sessionStore.removeItem(draftKey(orderId));
}
