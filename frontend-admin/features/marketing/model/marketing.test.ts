import { describe, expect, it } from "vitest";
import { EMPTY_FORM, autoName, copyOf, formProblem, toInput, withPlacement } from "./link-form";
import { ratio } from "./funnel";
import { DEFAULT_PERIOD, dayBefore, parsePeriod, periodQuery } from "./period";
import { hryvnias, toSpend } from "./spend-form";
import type { AdLink, AdMoney, AdRow } from "./types";
import { verdictOf } from "./verdict";

const row = (p: Partial<AdRow>): AdRow => ({ code: "a", clicks: 500, signedIn: 40, checkouts: 20, orders: 10, sales: 8, ...p });
const cash = (p: Partial<AdMoney>): AdMoney => ({
  code: "a", revenueMinor: 1_408_000, profitMinor: 713_400, unknownCost: 0, preliminary: false, spendMinor: 493_000, spendDays: 1, ...p,
});
const label = (r: Partial<AdRow>, m: Partial<AdMoney> | null, paid = true) =>
  verdictOf({ row: row(r), money: m && cash(m), paid }).label;

describe("вывод по рекламе", () => {
  it("первая реклама Максима: +2 204 ₴", () => {
    const v = verdictOf({ row: row({}), money: cash({}), paid: true });
    expect(v.label).toBe("Окупается");
    expect(v.text.replace(/\s/g, " ")).toContain("2 204");
  });
  it("деньги: в минус, около нуля (±10 % расхода)", () => {
    expect(label({}, { profitMinor: 100_000 })).toBe("В минус");
    expect(label({}, { profitMinor: 493_000 + 49_300 })).toBe("Около нуля");
    expect(label({}, { profitMinor: 493_000 + 49_400 })).toBe("Окупается");
    expect(label({}, { spendMinor: 0 })).toBe("Окупается");
  });
  it("сначала — то, из-за чего считать нельзя", () => {
    expect(label({ clicks: 0, sales: 0 }, {})).toBe("Проверьте ссылку");
    expect(label({ clicks: 0, sales: 0 }, { spendMinor: null })).toBe("Нет данных");
    expect(label({}, { spendMinor: null })).toBe("Укажите расход");
    expect(label({}, { spendMinor: null }, false)).toBe("Бесплатно");
    expect(label({}, { unknownCost: 1 })).toBe("Нет себестоимости");
    expect(label({}, null)).toBe("Идёт");
  });
  it("мало данных — рано судить, но 500 ₴ без продаж видно сразу", () => {
    expect(label({ clicks: 99, sales: 2 }, { spendMinor: 60_000 })).toBe("Рано судить");
    expect(label({ clicks: 99, sales: 0 }, { spendMinor: 49_999, profitMinor: 0 })).toBe("Рано судить");
    expect(label({ clicks: 99, sales: 0 }, { spendMinor: 50_000, profitMinor: 0 })).toBe("Нет продаж");
    expect(label({ clicks: 99, sales: 3 }, {})).toBe("Окупается");
  });
});

describe("новая ссылка", () => {
  it("просит недостающее и собирает название сама", () => {
    expect(formProblem(EMPTY_FORM)).toBe("Выберите товар");
    expect(formProblem({ ...EMPTY_FORM, target: "SEARCH", query: " " })).toBe("Напишите, что искать");
    const f = { ...EMPTY_FORM, productId: "p1", productTitle: "Attack Shark X11" };
    expect(formProblem(f)).toBeNull();
    expect(toInput(f, "27.12", "r1")).toEqual({
      requestId: "r1", name: "Attack Shark X11, 27.12", placement: "TIKTOK_PROMOTE", target: "PRODUCT", targetId: "p1", targetQuery: null, locale: "uk",
    });
    expect(toInput({ ...f, name: " Ролик 2 " }, "27.12", "r1").name).toBe("Ролик 2");
    expect(autoName({ ...EMPTY_FORM, target: "HOME" }, "27.12")).toBe("Главная, 27.12");
  });
  it("Telegram открывает только товар или главную", () => {
    expect(withPlacement({ ...EMPTY_FORM, target: "CATEGORY" }, "TELEGRAM_POST").target).toBe("PRODUCT");
    expect(withPlacement({ ...EMPTY_FORM, target: "HOME" }, "TELEGRAM_POST").target).toBe("HOME");
  });
  it("копия без удалённого товара", () => {
    const link = { placement: "QR", target: "PRODUCT", targetId: "p1", targetTitle: null, targetQuery: null, locale: "ru" } as AdLink;
    expect(copyOf(link)).toMatchObject({ placement: "QR", productId: null, locale: "ru", name: "" });
    expect(copyOf({ ...link, targetTitle: "Мышь" })).toMatchObject({ productId: "p1", productTitle: "Мышь" });
  });
});

describe("расход", () => {
  const f = { date: "2026-12-27", currency: "USD" as const, amount: "110", rate: "44,82" };
  it("доллары по курсу, запятая и пробелы понятны", () => {
    expect(toSpend(f, "2026-12-27")).toEqual({ input: { date: "2026-12-27", currency: "USD", inputMinor: 11_000, fxRate: 44.82 } });
    expect(hryvnias(f)).toBe(493_020);
    expect(toSpend({ ...f, currency: "UAH", amount: "4 930,50" }, "2026-12-27")).toMatchObject({ input: { inputMinor: 493_050, fxRate: null } });
  });
  it("говорит, чего не хватает", () => {
    expect(toSpend({ ...f, date: "2026-12-28" }, "2026-12-27")).toHaveProperty("problem");
    expect(toSpend({ ...f, amount: "-5" }, "2026-12-27")).toHaveProperty("problem", "Введите сумму");
    expect(toSpend({ ...f, rate: "0" }, "2026-12-27")).toHaveProperty("problem", "Введите курс доллара");
  });
});

describe("воронка", () => {
  it("доли от переходов", () => {
    expect(ratio(10, 3401).label).toBe("0,3 %");
    expect(ratio(1, 3401).label).toBe("< 0,1 %");
    expect(ratio(50, 100)).toEqual({ label: "50 %", width: 50 });
    expect(ratio(2, 0)).toEqual({ label: "—", width: 0 });
  });
});

describe("период", () => {
  it("запрос и запомненный выбор", () => {
    expect(periodQuery({ period: "7d" })).toBe("period=7d");
    expect(periodQuery({ period: "custom", from: "2026-12-24", to: "2026-12-26" })).toBe("period=custom&from=2026-12-24&to=2026-12-26");
    expect(parsePeriod("{")).toEqual(DEFAULT_PERIOD);
    expect(parsePeriod('{"period":"custom"}')).toEqual(DEFAULT_PERIOD);
    expect(dayBefore("2027-01-01")).toBe("2026-12-31");
  });
});
