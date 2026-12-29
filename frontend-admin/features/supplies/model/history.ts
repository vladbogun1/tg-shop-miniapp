/** История поставки словами. Сервер отдаёт, что сделали и что изменилось; сырые коды до человека не доходят. */
import { formatDate } from "@shop/core/time";
import { COST_KIND } from "./costs";
import { amount, FIELD_LABEL, typedNumber, units } from "./format";
import type { SupplyCorrected, SupplyCostChange, SupplyEntry, SupplyField, SupplyWord } from "./types";

export interface Told {
  title: string;
  lines: string[];
  /** Изменение прибыли по уже проданному; null — его не было или оно неизвестно. */
  profit: { before: number; after: number } | null;
}

const TITLE: Record<string, string> = {
  IMPORTED: "Поставка перенесена из старого раздела",
  CREATE: "Поставка создана",
  COPY: "Поставка создана как копия другой",
  ADD_PICTURES: "Добавлены скрины",
  ADD_LINE: "Добавлена позиция",
  READ: "Скрины прочитаны",
  READING: "Изменено чтение скринов",
  REVIEW: "Сверка обновлена",
  EDIT: "Исправлены данные",
  ANSWER: "Ответ на вопрос",
  ASK_AGAIN: "Отложенные вопросы заданы снова",
  UNDO: "Изменение отменено",
  RESTART: "Сверку начали заново",
  RESTART_BACK: "Вернули прошлую версию сверки",
  RATE: "Подставлен курс",
  CARDS: "Запущено заполнение карточек",
  CARDS_STOP: "Заполнение карточек остановлено",
  CARD_READY: "Карточка заполнена",
  CATALOG_CHANGED: "Товары магазина изменились",
  FIX: "Заказ зафиксирован",
  REOPEN: "Заказ снова открыт для сверки",
  TRANSPORT: "Изменена перевозка",
  BOX_OPEN: "Начат пересчёт коробки",
  BOX_COUNT: "Пересчитан товар",
  BOX_POST: "Коробка зачислена",
  BOX_REVERSE: "Приход коробки отменён",
  BOX_VOID: "Пересчёт коробки отменён",
  CONFIRM_RETAIL_PRICE: "Подтверждена цена продажи",
  DISCREPANCY_RESOLVE: "Решено, что делать с отложенным",
  DISCREPANCY_UNDO: "Отменено решение об отложенном",
  COSTS: "Изменены расходы",
  EXPENSE_FILE: "Изменены документы расхода",
  CORRECTION: "Исправлена принятая поставка",
  SHELF: "Изменён показ на сайте",
  PREORDER: "Изменён предзаказ",
  QUEUE_REMOVE: "Покупателя убрали из очереди",
  SPLIT: "Позиция разделена",
  JOIN: "Части позиции соединены",
  TRANSFER: "Товар перенесён между поставками",
  TRANSFER_UNDO: "Перенос отменён",
  MERGE: "Поставки объединены",
  MERGE_UNDO: "Объединение отменено",
  CANCEL: "Отменён заказ или его часть",
  CANCEL_UNDO: "Отмена заказа снята",
  DELETE: "Поставка удалена",
  RESTORE: "Поставка восстановлена",
};

/** Что появилось позже этого экрана, всё равно должно читаться. */
const UNKNOWN = "Изменение в поставке";

const COST_TITLE: Record<string, string> = {
  ADD: "Добавлен расход",
  CHANGE: "Изменён расход",
  REMOVE: "Удалён расход",
  CLOSE: "Все расходы учтены",
  OPEN: "Расходы снова открыты",
  FILE_ADDED: "К расходу добавлен документ",
  FILE_REMOVED: "Документ расхода удалён",
};

const CORRECTION_TITLE: Record<string, string> = {
  PRICE: "Исправлена закупка",
  RATE: "Исправлен курс заказа",
  QTY: "Исправлено количество",
  GOODS: "Исправлен товар",
  SUPPLY: "Принятый товар перенесён в другую поставку",
};

const BOXES = new Set(["BOX_OPEN", "BOX_POST", "BOX_REVERSE", "BOX_VOID"]);

const FREIGHT: Record<string, string> = { INCLUDED: "в сумме заказа", FREE: "бесплатная", WAITING: "ждём счёт", INVOICED: "счёт есть", UNKNOWN: "неизвестно" };

/** Значения, которые можно прочитать как есть; у остальных полей внутри ссылка или служебное слово. */
const SHOW: Partial<Record<string, (value: string) => string>> = {
  TITLE: (v) => v,
  SELLER: (v) => v,
  ORDER_NO: (v) => v,
  MODEL: (v) => v,
  COLOR: (v) => v,
  MARKING: (v) => v,
  CURRENCY: (v) => v,
  QTY: (v) => v,
  UNIT: typedNumber,
  TOTAL: (v) => (v === "NONE" ? "не указана" : typedNumber(v)),
  RATE: typedNumber,
  ORDERED_ON: formatDate,
  FREIGHT_DUE: formatDate,
  FREIGHT: (v) => FREIGHT[v] ?? "изменена",
};

function wordText(w: SupplyWord): string {
  const label = FIELD_LABEL[w.field as SupplyField] ?? "Карточка товара";
  const show = SHOW[w.field];
  if (w.hidden || !show) return label;
  const was = w.was ? show(w.was) : null;
  const becomes = w.becomes ? show(w.becomes) : "как прочитано";
  return was === null || was === becomes ? `${label}: ${becomes}` : `${label}: ${was} → ${becomes}`;
}

function costLines(c: SupplyCostChange): string[] {
  const lines: string[] = [];
  if (c.kind) lines.push([COST_KIND[c.kind as keyof typeof COST_KIND] ?? "Расход", c.amountMinor !== null && amount(c.amountMinor, c.currency ?? undefined)].filter(Boolean).join(" · "));
  if (c.units > 0) lines.push(`Изменилась закупка у ${units(c.units)}`);
  if (c.sold > 0) lines.push(`К этому дню продано ${units(c.sold)}`);
  return lines;
}

function correctionLines(c: SupplyCorrected): string[] {
  const lines = c.about ? [c.about] : [];
  const change = changeText(c);
  if (change) lines.push(change);
  if (c.sold > 0) lines.push(`К этому дню продано ${units(c.sold)}`);
  if (c.sales.length > 0) lines.push(`Пересчитано заказов: ${c.sales.length}`);
  return lines;
}

function changeText({ kind, was, became, currency }: SupplyCorrected): string | null {
  if (became === null) return null;
  const say = (v: string) => {
    if (kind === "PRICE") return amount(Number(v), currency ?? "UAH");
    if (kind === "RATE") return typedNumber(v);
    if (kind === "QTY") return units(Number(v));
    return kind === "SUPPLY" ? `№${v}` : v;
  };
  return was === null ? say(became) : `${say(was)} → ${say(became)}`;
}

const profitOf = (c: { profitBefore: number | null; profitAfter: number | null } | null) =>
  c && c.profitBefore !== null && c.profitAfter !== null && c.profitBefore !== c.profitAfter ? { before: c.profitBefore, after: c.profitAfter } : null;

function titleOf(e: SupplyEntry): string {
  if (e.costs) return COST_TITLE[e.costs.action] ?? TITLE.COSTS;
  if (e.correction) return CORRECTION_TITLE[e.correction.kind] ?? TITLE.CORRECTION;
  const title = TITLE[e.type] ?? UNKNOWN;
  return BOXES.has(e.type) && e.note ? `${title} №${e.note}` : title;
}

/** Пометка команды, если она написана для человека: «показали: такой-то товар» и число скринов. */
function noteText(e: SupplyEntry): string | null {
  if (!e.note) return null;
  if (e.type === "SHELF") {
    const [action, ...names] = e.note.split(": ");
    return [SHELF_TEXT[action] ?? "Изменено", names.join(": ")].filter(Boolean).join(": ");
  }
  if (e.type === "PREORDER") return e.note.startsWith("ON") ? "Включён" : "Выключен";
  return null;
}

/** Снятое разом: перечислять каждый ответ незачем, важны вписанные товары. */
const WHOLE = new Set(["RESTART", "RESTART_BACK"]);

const SHELF_TEXT: Record<string, string> = { SHOW: "Показан на сайте", HIDE: "Скрыт с сайта", LATER: "Покажем после прихода", KEEP_HIDDEN: "Оставлен скрытым", UNDECIDED: "Решение о показе снято" };

export function tell(e: SupplyEntry): Told {
  const note = noteText(e);
  const lines = [
    ...(note ? [note] : []),
    ...(e.costs ? costLines(e.costs) : []),
    ...(e.correction ? correctionLines(e.correction) : []),
    // Один и тот же ответ может лечь на несколько строк заказа.
    ...(WHOLE.has(e.type) ? [] : new Set(e.said.map(wordText))),
    ...e.added.filter((x) => !e.removed.includes(x)).map((x) => `Добавлено: ${x}`),
    ...e.removed.filter((x) => !e.added.includes(x)).map((x) => `Убрано: ${x}`),
    ...(e.reason ? [`Причина: ${e.reason}`] : []),
  ];
  return { title: titleOf(e), lines, profit: profitOf(e.costs) ?? profitOf(e.correction) };
}
