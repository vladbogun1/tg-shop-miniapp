/** Сообщение менеджера с реквизитами: номера вымышленные, но проходят контрольную сумму (репозиторий публичный). */
export const CARD = "4242424242424242";
export const TTN = "59000000000001";

/** IBAN с верной контрольной суммой для выдуманных 25 цифр счёта. */
function fakeIban(bban: string): string {
  const all = `${bban}301000`; // «UA» → 30 10, место под контрольную сумму — 00
  let rest = 0;
  for (const d of all) rest = (rest * 10 + Number(d)) % 97;
  return `UA${String(98 - rest).padStart(2, "0")}${bban}`;
}
export const IBAN = fakeIban("0000000000001234567890000");

export const requisites = (orderShort: string): string =>
  [
    `Вітаємо! Реквізити для оплати замовлення ${orderShort}:`,
    "",
    `IBAN: ${IBAN}`,
    "Отримувач: ФОП Тестовий Отримувач",
    `Картка: ${CARD.replace(/(\d{4})(?=\d)/g, "$1 ")}`,
    `ТТН ${TTN}`,
    "",
    "https://chisetup.com.ua/product/e2e-kepka",
    "Питання — пишіть сюди: https://t.me/example",
  ].join("\n");
