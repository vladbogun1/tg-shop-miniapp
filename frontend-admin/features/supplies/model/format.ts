/** Слова и числа раздела «Поставки». Деньги приходят с сервера готовыми, здесь только их вид. */
import { money } from "@shop/core/money";
import type { SupplyField, SupplyStep } from "./types";

export function plural(n: number, one: string, few: string, many: string): string {
  const tens = Math.abs(n) % 100;
  const last = tens % 10;
  if (tens > 10 && tens < 20) return many;
  if (last === 1) return one;
  return last > 1 && last < 5 ? few : many;
}

const count = (one: string, few: string, many: string) => (n: number) => `${n} ${plural(n, one, few, many)}`;

/** Неразрывный пробел: число не остаётся на строке без «шт.». */
export const units = (n: number) => `${n}\u00a0шт.`;
export const positions = count("позиция", "позиции", "позиций");
export const questions = count("вопрос", "вопроса", "вопросов");
export const pictures = count("скрин", "скрина", "скринов");
export const cards = count("карточка", "карточки", "карточек");

const SIGN: Record<string, string> = { CNY: "¥", USD: "$", EUR: "€", PLN: "zł", UAH: "₴" };

/** Валюты заказа и расходов: в каждом списке одинаково и в одном порядке. */
export const CURRENCIES = Object.entries({ CNY: "юань", UAH: "гривна", USD: "доллар", EUR: "евро", PLN: "злотый" }).map(([value, name]) => ({ value, label: `${SIGN[value]} ${name}` }));

export const currencySign = (currency: string | undefined) => (currency ? (SIGN[currency] ?? currency) : "");

/** Сумма в валюте заказа; без валюты — просто число. */
export function amount(minor: number | null | undefined, currency: string | undefined): string {
  return minor === null || minor === undefined ? "—" : money(minor, currencySign(currency)).trim();
}

/** Число, как его хранит поле («12.50»), — человеку. Чужой текст не трогаем. */
export function typedNumber(value: string): string {
  return value.replace(/\.00$/, "").replace(".", ",");
}

/** «Скрин 2»; «№ 01» у строки. */
export const ordinal = (n: number) => String(n).padStart(2, "0");

/** Что у товара не совпало с заказом или не указано — слова для `missing`; те же, что в вопросах с сервера. */
export const FEATURE_LABEL: Record<string, string> = {
  GENERATION: "версия",
  COLOR: "цвет",
  SURFACE: "поверхность",
  BASE: "основа",
  PACKAGING: "упаковка",
  SIZE: "размер",
  CUT: "раскрой",
  SET_SIZE: "количество в комплекте",
  CONNECTOR: "разъём",
  MICROPHONE: "микрофон",
};

/** Как назвать поле в предупреждении о несохранённой правке. */
export const FIELD_LABEL: Partial<Record<SupplyField, string>> = {
  TITLE: "Название поставки",
  ON_HAND: "Товар уже у меня",
  FREIGHT: "Доставка",
  FREIGHT_DUE: "Срок счёта за доставку",
  RATE: "Курс",
  UPLOAD: "Скрины",
  SUPPLIER: "Поставщик",
  SELLER: "Продавец на скрине",
  ORDER_NO: "Номер заказа",
  ORDERED_ON: "Дата заказа",
  CURRENCY: "Валюта",
  TOTAL: "Сумма заказа",
  STATE: "Строка заказа",
  NAME: "Сверка со скрином",
  MODEL: "Название в заказе",
  COLOR: "Цвет",
  MARKING: "Вариант в заказе",
  QTY: "Количество",
  UNIT: "Цена закупки",
  PRODUCT: "Товар магазина",
  PRODUCT_REASON: "Почему этот товар",
  CARD: "Общая карточка",
  VARIANT: "Вариант",
  CARD_TITLE: "Название карточки",
  CARD_CATEGORY: "Категория",
  CARD_BRAND: "Бренд",
  CARD_PRICE: "Цена продажи",
  CARD_TEXT: "Описание",
  CARD_SPECS: "Характеристики",
  CARD_PHOTOS: "Фото",
};

const WHY_READING: Record<string, string> = {
  AI_NOT_CONFIGURED: "ИИ не настроен",
  AI_DISABLED: "ИИ или чтение накладных выключены в настройках",
  AI_DAY_LIMIT: "Исчерпан дневной лимит ИИ",
  AI_MONTH_LIMIT: "Исчерпан месячный лимит ИИ",
  AI_FAILED: "ИИ не ответил",
  AI_BUSY: "ИИ занят, попробуйте позже",
  AI_KEY_REJECTED: "Провайдер ИИ отклонил ключ",
  AI_DEADLINE: "Не успели прочитать за отведённое время",
  AI_RESTARTED: "Сервер перезапускался во время чтения",
  AI_FILES_GONE: "Оригиналы скринов уже удалены",
  AI_FILE_NOT_FOUND: "Скрин не найден",
  CANCELED: "Чтение остановили",
};

export const whyReading = (code: string) => WHY_READING[code] ?? WHY_READING[`AI_${code}`] ?? "Чтение прервалось";

/** Большая кнопка внизу: что она делает и что после этого будет. */
export function stepText(step: SupplyStep, n: { questions: number; look: number; choose: number; onHand: boolean }): { action: string; note: string } {
  const text: Record<SupplyStep, { action: string; note: string }> = {
    WAIT_READING: { action: "Читаем скрины", note: "Можно закрыть страницу: чтение продолжится" },
    ADD_GOODS: { action: "Добавить товары", note: "В заказе пока нет ни одной позиции" },
    ANSWER: { action: `Разобрать ${questions(n.questions)}`, note: "Остатки пока не изменятся" },
    LOOK: { action: `Сверить ${positions(n.look)}`, note: "Числа прочитаны. Сравните их со скрином" },
    CHOOSE_PRODUCT: { action: `Выбрать товар · ${n.choose}`, note: "Нужно понять, какие это товары магазина" },
    SET_RATE: { action: "Указать курс", note: "Без курса не посчитать закупку" },
    CHECK_MONEY: { action: "Проверить сумму", note: "Позиции и итог заказа не сходятся" },
    FINISH_DEFERRED: { action: "Вернуться к отложенному", note: "Без этих ответов заказ не зафиксировать" },
    FIX: n.onHand
      ? { action: "Пересчитать коробку", note: "Зафиксируем заказ и откроем пересчёт" }
      : { action: "Зафиксировать заказ", note: "Создадим заказ без зачисления на склад" },
    RECEIVE: { action: "Получить коробку", note: "Пересчитаем, что приехало" },
    RESOLVE: { action: "Разобрать расхождение", note: "Спорные единицы хранятся отдельно" },
    ENTER_FREIGHT: { action: "Внести доставку", note: "После этого посчитаем закупку каждой штуки" },
    COMPLETE_CARDS: { action: "Заполнить карточки", note: "Без этого товар не показать на сайте" },
    PUBLISH: { action: "Проверить карточки", note: "Новые товары ещё не показаны на сайте" },
    NOTHING: { action: "К поставкам", note: "Все действия выполнены" },
  };
  return text[step];
}
