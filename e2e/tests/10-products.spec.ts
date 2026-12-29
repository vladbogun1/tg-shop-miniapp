/**
 * Product editor vs. stock changed "in parallel" (an order placed, another admin) while the form
 * is open:
 *  - saving an unrelated edit must not write the stale stock back;
 *  - a page opened before the stock left the form cannot type one: 409;
 *  - «Исправить остаток» from a stale number is refused, shows the fresh one and asks again.
 */
import { PRODUCT } from "../lib/seed";
import { dialog, expect, test, toast } from "../lib/test";

test("правка описания не перезаписывает остаток, изменённый параллельно", async ({ page, api }) => {
  await page.goto(`/products?edit=${PRODUCT.socks}`);
  const modal = dialog(page, "Редактировать товар");
  const description = modal.getByRole("textbox", { name: "Описание", exact: true });
  await expect(description).toHaveValue("Тёплые носки.");

  // Meanwhile three pairs are sold.
  await api.setProductStock(PRODUCT.socks, 37);

  await description.fill("Тёплые носки. Шерсть 80%.");
  await modal.getByRole("button", { name: "Сохранить", exact: true }).click();
  await expect(toast(page, "Сохранено")).toBeVisible();
  await expect(modal).toBeHidden();

  const p = await api.product(PRODUCT.socks);
  expect(p.description).toBe("Тёплые носки. Шерсть 80%.");
  expect(p.stock).toBe(37);
});

test("остаток числом не принимается ни формой, ни быстрой правкой", async ({ api }) => {
  const before = await api.product(PRODUCT.socks);
  for (const [path, body] of [
    [`/api/admin/products/${PRODUCT.socks}`, { title: before.title, priceMinor: before.priceMinor, stock: before.stock + 5 }],
    [`/api/admin/products/${PRODUCT.socks}/quick`, { stock: before.stock + 5 }],
  ] as const) {
    const res = await api.raw("patch", path, body);
    expect(res.status).toBe(409);
    expect((res.body as { code?: string }).code).toBe("STOCK_NOT_EDITED_HERE");
  }
  expect((await api.product(PRODUCT.socks)).stock).toBe(before.stock);
});

test("остаток сдвинулся, пока шторка открыта: отказ, новое число и вопрос заново", async ({ page, api }) => {
  await page.goto(`/products?edit=${PRODUCT.scarf}`);
  const modal = dialog(page, "Редактировать товар");
  await modal.getByRole("button", { name: "Шаг 3: Цена и склад" }).click();
  await modal.getByRole("button", { name: "Исправить остаток" }).click();
  const sheet = page.getByRole("dialog", { name: "Исправить остаток", exact: true });
  await expect(sheet.getByText("сейчас 12 шт")).toBeVisible();

  // Meanwhile 3 scarves are sold.
  await api.setProductStock(PRODUCT.scarf, 9);

  await sheet.getByRole("button", { name: /^Нашли на полке/ }).click();
  await sheet.getByRole("button", { name: "2", exact: true }).click();
  await sheet.getByRole("button", { name: "Исправить", exact: true }).click();
  await expect(sheet.getByRole("alert")).toBeVisible();
  await expect(sheet.getByText("сейчас 9 шт")).toBeVisible();
  expect((await api.product(PRODUCT.scarf)).stock).toBe(9);

  // A deliberate decision on the fresh number goes through.
  await sheet.getByRole("button", { name: "2", exact: true }).click();
  await sheet.getByRole("button", { name: "Исправить", exact: true }).click();
  await expect(sheet).toBeHidden();
  await expect.poll(async () => (await api.product(PRODUCT.scarf)).stock).toBe(11);
});

test("первый вариант забирает всю полку, вариант со штуками не удаляется, пустой удаляется", async ({ page, api }) => {
  const before = (await api.product(PRODUCT.socks)).stock;
  const variants = async () => ((await api.product(PRODUCT.socks)).variants ?? []).map((v) => [v.name, v.stock]);
  const open = async () => {
    await page.goto(`/products?edit=${PRODUCT.socks}`);
    const modal = dialog(page, "Редактировать товар");
    await modal.getByRole("button", { name: "Шаг 3: Цена и склад" }).click();
    return modal;
  };
  const save = async (modal: Awaited<ReturnType<typeof open>>) => {
    await modal.getByRole("button", { name: "Сохранить", exact: true }).click();
    await expect(modal).toBeHidden();
  };

  let modal = await open();
  await modal.getByRole("button", { name: "Добавить", exact: true }).click();
  await modal.getByRole("textbox", { name: "Вариант 1: название" }).fill("M");
  await expect(modal.getByText(`Все ${before} шт. на полке станут «M»`)).toBeVisible();
  await modal.getByRole("button", { name: "Добавить", exact: true }).click();
  await modal.getByRole("textbox", { name: "Вариант 2: название" }).fill("L");
  await save(modal);
  await expect.poll(variants).toEqual([["M", before], ["L", 0]]);

  modal = await open();
  const remove = modal.getByRole("button", { name: "Удалить вариант" });
  await expect(remove).toHaveCount(2);
  await remove.first().click();
  await expect(toast(page, "Сначала исправьте остаток до нуля")).toBeVisible();
  await expect(remove).toHaveCount(2);
  await remove.last().click();
  await expect(remove).toHaveCount(1);
  await save(modal);
  await expect.poll(variants).toEqual([["M", before]]);
  expect((await api.product(PRODUCT.socks)).stock).toBe(before);
});
