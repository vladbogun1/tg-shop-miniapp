/**
 * Тексты доставки страницы заказа и оформления (посылка, «Відстежити», наложка, «сумма без доставки»), история состава заказа — по-русски.
 * НЕ в общем словаре: грузятся только этими экранами через `useOrderDeliveryT()` / `useCheckoutT()` (бюджет бандла).
 */

export const orderDeliveryRu = {
  "parcel.title": "Посылка",
  "parcel.track": "Отследить",
  "parcel.cod": "К оплате при получении: {amount}",
  "delivery.cost.note": "Сумма — без доставки: доставку оплачиваете отдельно Новой почте при получении, мы её не берём.",
  "order.history.hide": "Скрыть изменения",
  "order.history.show": "Показать изменения",
  "order.history.instead": "Вместо:",
  "order.history.added": "Добавлено после оформления",
  "order.history.quantity": "Количество",
  "order.history.from": "Из заказа",
  "order.history.oneParcel": "едут одной посылкой",
  "order.history.units": "{n} из {total}",
  "order.history.returned": "Возврат",
  "order.history.refunded": "деньги возвращены",
  "order.history.exchange": "Обмен",
  "order.history.exchangeOrder": "взамен — заказ",
  "order.history.gone": "Убрано из заказа: {n}",
  "order.history.prize": "Приз кейса:",
  "order.history.prizeSwapped": "вы выбрали промокод",
  "order.history.initialTotal": "При оформлении",
  "order.history.reason.OUT_OF_STOCK": "нет в наличии",
  "order.history.reason.CUSTOMER_ASKED": "по вашей просьбе",
};
