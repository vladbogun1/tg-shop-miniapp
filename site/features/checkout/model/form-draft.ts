/**
 * What the customer typed in the checkout, kept while they go to sign in and come back (this tab only).
 * Read once: the form takes it and the storage is cleared.
 */
import { sessionStore } from "@shop/core/storage";
import type { DeliveryDraft } from "@shop/customer/delivery/draft";

const KEY = "checkout-draft";

export interface CheckoutFormDraft {
  phone: string;
  comment: string;
  delivery: DeliveryDraft;
}

export function keepFormDraft(draft: CheckoutFormDraft): void {
  sessionStore.setJson(KEY, draft);
}

export function takeFormDraft(): CheckoutFormDraft | null {
  const draft = sessionStore.getJson<CheckoutFormDraft>(KEY);
  sessionStore.removeItem(KEY);
  return draft?.delivery?.recipient ? draft : null;
}
