/** Тексты доставки страницы заказа и оформления — Ukrainian. Те же ключи, что в `order-delivery-ru.ts`. */
import type { orderDeliveryRu } from "./order-delivery-ru";

export const orderDeliveryUk: Record<keyof typeof orderDeliveryRu, string> = {
  "parcel.title": "Посилка",
  "parcel.track": "Відстежити",
  "parcel.cod": "До сплати під час отримання: {amount}",
  "delivery.cost.note": "Сума — без доставки: доставку сплачуєте окремо Новій пошті при отриманні, ми її не беремо.",
  "order.history.hide": "Сховати зміни",
  "order.history.show": "Показати зміни",
  "order.history.instead": "Замість:",
  "order.history.added": "Додано після оформлення",
  "order.history.quantity": "Кількість",
  "order.history.from": "Із замовлення",
  "order.history.oneParcel": "їдуть однією посилкою",
  "order.history.units": "{n} з {total}",
  "order.history.returned": "Повернення",
  "order.history.refunded": "кошти повернено",
  "order.history.exchange": "Обмін",
  "order.history.exchangeOrder": "натомість — замовлення",
  "order.history.gone": "Прибрано із замовлення: {n}",
  "order.history.prize": "Приз кейса:",
  "order.history.prizeSwapped": "ви обрали промокод",
  "order.history.initialTotal": "Під час оформлення",
  "order.history.reason.OUT_OF_STOCK": "немає в наявності",
  "order.history.reason.CUSTOMER_ASKED": "на ваше прохання",
};
