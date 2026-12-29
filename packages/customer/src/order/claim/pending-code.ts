/**
 * Почта, на которую ушёл код: уход в почтовое приложение часто закрывает Mini App, и по возвращении форма должна
 * открыться на шаге «введите код», а не с начала. Живёт столько же, сколько код.
 */
import { now } from "@shop/core/time";
import { localStore } from "@shop/core/storage";

const STORED_AS = "guest-claim-v1";
const LIVES_MS = 10 * 60_000;

export function pendingCodeEmail(): string | null {
  const saved = localStore.getJson<{ email?: unknown; until?: unknown }>(STORED_AS);
  if (!saved || typeof saved.email !== "string" || typeof saved.until !== "number") return null;
  return saved.until > now().getTime() ? saved.email : null;
}

export function rememberCodeSent(email: string): void {
  localStore.setJson(STORED_AS, { email, until: now().getTime() + LIVES_MS });
}

export function forgetCode(): void {
  localStore.removeItem(STORED_AS);
}
