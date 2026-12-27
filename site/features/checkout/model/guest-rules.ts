/**
 * What an order without signing in may be, repeated from the server (order.app.GuestCheckout) for a quick answer:
 * a Nova Poshta branch or parcel locker, a few units. The numbers come with the offer.
 */
import type { GuestOffer } from "@shop/core/types";
import type { DeliveryTab } from "@shop/customer/delivery/tabs";

export function guestTabs(tabs: readonly DeliveryTab[]): DeliveryTab[] {
  return tabs.filter((tab) => tab === "WAREHOUSE" || tab === "POSTOMAT");
}

/** The first limit is per size or colour of a product, as the server counts. */
export function overGuestLimit(lines: readonly { productId: string; variantId?: string | null; quantity: number }[], offer: GuestOffer): boolean {
  const perLine = new Map<string, number>();
  let units = 0;
  for (const l of lines) {
    units += l.quantity;
    const key = `${l.productId}:${l.variantId ?? ""}`;
    perLine.set(key, (perLine.get(key) ?? 0) + l.quantity);
  }
  return units > offer.maxUnits || [...perLine.values()].some((n) => n > offer.maxPerProduct);
}
