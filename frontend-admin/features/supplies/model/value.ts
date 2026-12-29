/** Что человек ввёл в поле → значение в том виде, в котором его хранит сервер (`SupplyEdit.java`). */
import { priceDecimal, toMinor } from "@shop/core/money";

export type ValueKind = "money" | "count" | "rate" | "text" | "date";

const FORM: Record<Exclude<ValueKind, "text">, RegExp> = {
  // Дату собирает поле браузера, сюда она приходит уже как «2026-12-31».
  date: /^\d{4}-\d{2}-\d{2}$/,
  money: /^\d{1,9}(\.\d{1,2})?$/,
  count: /^[1-9]\d{0,3}$/,
  rate: /^\d{1,6}(\.\d{1,4})?$/,
};

const TEXT_LIMIT = 255;

/** `null` — так записать нельзя; пустая строка — «вернуть прочитанное». */
export function cleanValue(kind: ValueKind, typed: string): string | null {
  if (kind === "text") {
    const text = typed.trim();
    return text.length > TEXT_LIMIT ? null : text;
  }
  const v = typed.replace(/\s/g, "").replace(",", ".");
  if (v === "") return "";
  if (!FORM[kind].test(v)) return null;
  if (kind === "rate") return Number(v) > 0 ? v : null;
  return kind === "money" ? priceDecimal(toMinor(v)) : v;
}

export const VALUE_HINT: Record<ValueKind, string> = {
  money: "Число, не больше двух знаков после запятой",
  count: "Целое число от 1 до 9999",
  rate: "Число больше нуля, не больше четырёх знаков после запятой",
  text: "Не длиннее 255 знаков",
  date: "Выберите день",
};
