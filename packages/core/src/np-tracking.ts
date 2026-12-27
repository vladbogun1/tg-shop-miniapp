/** Публичная страница отслеживания «Нової пошти» по номеру ТТН — единственное место с этим адресом. */
export const npTrackingUrl = (ttn: string): string =>
  `https://novaposhta.ua/tracking/?cargo_number=${encodeURIComponent(ttn)}`;
