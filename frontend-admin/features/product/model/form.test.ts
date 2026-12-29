import { describe, expect, it } from "vitest";
import {
  countStaleTranslations,
  createBody,
  createErrors,
  editBody,
  firstCreateError,
  initialForm,
  isCompareAtInvalid,
  stepError,
  stepValid,
} from "./form";
import { S } from "./steps";
import { product } from "./test-helpers";

const full = product({
  id: "p1",
  title: " Мышь ",
  description: "Описание",
  priceMinor: 125050,
  compareAtMinor: 150000,
  stock: 4,
  slug: "mysh",
  categoryId: "c1",
  brandRef: { id: "b1", name: "Lamzu" } as never,
  condition: "USED",
  conditionNote: "царапина",
  images: [
    { id: 2, url: "k2", sortOrder: 2 },
    { id: 1, url: "k1", sortOrder: 1 },
    { id: 3, sortOrder: 3 },
  ] as never,
  variants: [{ id: "v1", name: "Чёрная", stock: 3, sortOrder: 0 }] as never,
});

describe("initialForm", () => {
  it("новый товар: пустая форма, состояние NEW", () => {
    const f = initialForm(null);
    expect(f).toMatchObject({ title: "", priceMajor: "", active: false, condition: "NEW", categoryId: "", variants: [], imageKeys: [] });
    expect(f.brand).toEqual({ id: null, name: "" });
  });
  it("правка: деньги в гривнах, фото по sortOrder без пустых, id вариантов сохраняются", () => {
    const f = initialForm(full);
    expect(f.priceMajor).toBe("1250.5");
    expect(f.compareAtMajor).toBe("1500");
    expect(f.imageKeys).toEqual(["k1", "k2"]);
    expect(f.variants).toEqual([{ id: "v1", name: "Чёрная", stock: 3 }]);
    expect(f.brand).toEqual({ id: "b1", name: "Lamzu" });
  });
});

describe("editBody", () => {
  const base = { attrKeys: null };
  it("остаток карточкой не меняют", () => {
    expect(editBody(initialForm(product({ stock: 5 })), base)).not.toHaveProperty("stock");
  });
  it("в характеристиках остаются только ключи схемы категории", () => {
    const f = { ...initialForm(product()), specs: { dpi: 1, junk: 2 } as never };
    expect(editBody(f, { ...base, attrKeys: new Set(["dpi"]) }).specs).toEqual({ dpi: 1 });
    expect(editBody(f, base).specs).toEqual({ dpi: 1, junk: 2 });
  });
  it("бренд: id, иначе имя, иначе пустой brandId (очистить)", () => {
    const f = initialForm(product());
    expect(editBody({ ...f, brand: { id: "b1", name: "X" } }, base)).toMatchObject({ brandId: "b1" });
    expect(editBody({ ...f, brand: { id: null, name: " Новый " } }, base)).toMatchObject({ brandName: "Новый" });
    expect(editBody(f, base)).toMatchObject({ brandId: "" });
  });
  it("примечание к состоянию очищается у NEW; overrides попадают в тело", () => {
    const f = { ...initialForm(product()), conditionNote: "x" };
    expect(editBody(f, base).conditionNote).toBe("");
    expect(editBody(f, base, { active: false })).toMatchObject({ active: false });
  });
  it("варианты: пустые имена отбрасываются, сохранённые идут без остатка, новый — с нуля", () => {
    const f = initialForm(full);
    f.variants.push({ name: "  ", stock: 1 }, { name: " Белая ", stock: 2 });
    expect(editBody(f, base).variants).toEqual([{ id: "v1", name: "Чёрная" }, { name: "Белая", stock: 0 }]);
  });
});

describe("createBody / createErrors", () => {
  it("создание скрытое и без штук", () => {
    const f = { ...initialForm(null), title: " Новый ", priceMajor: "10", categoryId: "c1" };
    expect(createBody(f)).toMatchObject({ title: "Новый", priceMinor: 1000, stock: 0, active: false, currency: "UAH" });
  });
  it("ошибки по порядку полей", () => {
    const errors = createErrors(initialForm(null), true);
    expect(firstCreateError(errors)).toBe("Укажите название");
    expect(errors).toMatchObject({ category: "Выберите категорию", price: "Укажите цену больше 0" });
    expect(createErrors({ ...initialForm(null), title: "a", categoryId: "c", priceMajor: "1" }, false).category).toBe("Выберите подкатегорию");
    expect(firstCreateError(createErrors({ ...initialForm(null), title: "a", categoryId: "c", priceMajor: "1" }, true))).toBeUndefined();
  });
});

describe("шаги", () => {
  it("старая цена должна быть больше текущей", () => {
    const f = { ...initialForm(null), priceMajor: "100", compareAtMajor: "100" };
    expect(isCompareAtInvalid(f)).toBe(true);
    expect(isCompareAtInvalid({ ...f, compareAtMajor: "150" })).toBe(false);
    expect(isCompareAtInvalid({ ...f, compareAtMajor: "" })).toBe(false);
  });
  it("stepValid / stepError", () => {
    const f = initialForm(null);
    expect(stepValid(S.basics, f, true)).toBe(false);
    expect(stepValid(S.basics, { ...f, title: "x" }, true)).toBe(true);
    expect(stepValid(S.pricing, { ...f, active: true }, true)).toBe(false);
    expect(stepError(S.pricing, { ...f, active: true })).toBe("Товару на витрине нужна цена больше 0");
    expect(stepValid(S.category, f, false)).toBe(false);
    expect(stepValid(S.review, f, false)).toBe(true);
    expect(stepError(S.review, f)).toBeUndefined();
  });
});

describe("countStaleTranslations", () => {
  const tr = [
    { entityType: "PRODUCT", entityId: "p1", field: "title" },
    { entityType: "PRODUCT", entityId: "p1", field: "description" },
    { entityType: "PRODUCT", entityId: "other", field: "title" },
    { entityType: "VARIANT", entityId: "v1", field: "name" },
  ];
  it("считает только тексты, которые правка реально меняет", () => {
    const f = initialForm(full);
    expect(countStaleTranslations({ ...f, title: full.title }, full, tr)).toBe(0);
    expect(countStaleTranslations({ ...f, title: "Другое" }, full, tr)).toBe(1);
    const renamed = { ...f, variants: [{ id: "v1", name: "Белая", stock: 3 }] };
    expect(countStaleTranslations({ ...renamed, description: "Новое" }, full, tr)).toBe(2);
  });
});
