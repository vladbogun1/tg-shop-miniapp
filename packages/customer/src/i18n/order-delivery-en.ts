/** Тексты доставки страницы заказа и оформления — English. Те же ключи, что в `order-delivery-ru.ts`. */
import type { orderDeliveryRu } from "./order-delivery-ru";

export const orderDeliveryEn: Record<keyof typeof orderDeliveryRu, string> = {
  "parcel.title": "Parcel",
  "parcel.track": "Track",
  "parcel.cod": "To pay on receipt: {amount}",
  "delivery.cost.note": "The total excludes shipping: you pay it separately to Nova Poshta on receipt, not to us.",
  "order.history.hide": "Hide changes",
  "order.history.show": "Show changes",
  "order.history.instead": "Instead of:",
  "order.history.added": "Added after checkout",
  "order.history.quantity": "Quantity",
  "order.history.from": "From order",
  "order.history.oneParcel": "shipped in one parcel",
  "order.history.units": "{n} of {total}",
  "order.history.returned": "Returned",
  "order.history.refunded": "money refunded",
  "order.history.exchange": "Exchanged",
  "order.history.exchangeOrder": "replaced by order",
  "order.history.gone": "Removed from the order: {n}",
  "order.history.prize": "Case prize:",
  "order.history.prizeSwapped": "you chose a promo code",
  "order.history.initialTotal": "At checkout",
  "order.history.reason.OUT_OF_STOCK": "out of stock",
  "order.history.reason.CUSTOMER_ASKED": "at your request",
};
