/**
 * The token of a letter's link: `/o/<id>#<token>`. The fragment never reaches a server, and it leaves the address
 * bar at once — before the address can be copied, shared or written down by anything on the page. Until the
 * customer proves it is them, the token waits in this tab, so a reload does not send them back to the letter.
 */
import { sessionStore } from "@shop/core/storage";

const keyOf = (orderId: string) => `guest-link:${orderId}`;

/** A token is long base64url; anything else in the fragment (#chat) is an ordinary anchor. */
export function tokenOf(hash: string): string | null {
  const m = /^#([A-Za-z0-9_-]{20,200})$/.exec(hash);
  return m ? m[1] : null;
}

/** Takes the token out of the address (into the tab's memory) and returns the one waiting for this order. */
export function takeLinkToken(orderId: string): string | null {
  const { hash, pathname, search } = window.location;
  const token = tokenOf(hash);
  if (!token) return sessionStore.getItem(keyOf(orderId));
  sessionStore.setItem(keyOf(orderId), token);
  window.history.replaceState(window.history.state, "", pathname + search);
  return token;
}

export function forgetLinkToken(orderId: string): void {
  sessionStore.removeItem(keyOf(orderId));
}
