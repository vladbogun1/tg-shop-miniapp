/**
 * What an order without signing in may be, repeated from the server (order.app.GuestCheckout) for a quick answer:
 * a Nova Poshta branch or parcel locker, a few units. The numbers come with the offer.
 */
import type { GuestOffer } from "@shop/core/types";
import type { DeliveryTab } from "@shop/customer/delivery/tabs";

export function guestTabs(tabs: readonly DeliveryTab[]): DeliveryTab[] {
  return tabs.filter((tab) => tab === "WAREHOUSE" || tab === "POSTOMAT");
}

/** Units of one product count together whatever the size or colour. */
export function overGuestLimit(lines: readonly { productId: string; quantity: number }[], offer: GuestOffer): boolean {
  const perProduct = new Map<string, number>();
  let units = 0;
  for (const l of lines) {
    units += l.quantity;
    perProduct.set(l.productId, (perProduct.get(l.productId) ?? 0) + l.quantity);
  }
  return units > offer.maxUnits || [...perProduct.values()].some((n) => n > offer.maxPerProduct);
}
