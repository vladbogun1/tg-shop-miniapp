/**
 * «Товары» list: search, status filter counters, «на витрине» switch with the «Отменить» toast,
 * archive → «Архив» → «Восстановить». Uses its own seeded «E2E Термос» (READY, on the storefront).
 */
import type { Locator, Page } from "@playwright/test";
import { EXTRA_PRODUCT } from "../lib/seed";
import { dialog, expect, test, toast } from "../lib/test";

function productRow(page: Page, title: string): Locator {
  return page.locator("div.card").filter({ has: page.getByRole("heading", { level: 3, name: title, exact: true }) });
}

function filterChip(page: Page, label: string): Locator {
  return page.getByRole("button", { name: new RegExp(`^${label}\\s*\\d+$`) });
}

async function chipCount(loc: Locator): Promise<number> {
  return Number(((await loc.innerText()).match(/(\d+)\s*$/) ?? [0, 0])[1]);
}

test("поиск, «на витрине» с отменой, счётчик «Скрытые», архив и восстановление", async ({ page, api }) => {
  await page.goto("/products");
  await expect(page.getByRole("heading", { name: "Товары", level: 1 })).toBeVisible();
  const row = productRow(page, "E2E Термос");

  await page.getByLabel("Поиск по названию").fill("термос");
  await expect(row).toBeVisible();
  await expect(productRow(page, "E2E Кепка")).toHaveCount(0);
  await page.getByLabel("Поиск по названию").fill("");
  await expect(productRow(page, "E2E Кепка")).toBeVisible();

  const hiddenBefore = await chipCount(filterChip(page, "Скрытые"));

  // Hide: toast with «Отменить», badge «скрыт», counter +1, API inactive.
  await row.getByRole("switch").click();
  await expect(toast(page, "«E2E Термос» скрыт с витрины")).toBeVisible();
  await expect(row.getByText("скрыт", { exact: true })).toBeVisible();
  await expect.poll(() => chipCount(filterChip(page, "Скрытые"))).toBe(hiddenBefore + 1);
  expect((await api.product(EXTRA_PRODUCT.thermos)).active).toBe(false);

  // «Отменить» puts it back.
  await page.getByRole("button", { name: "Отменить" }).last().click();
  await expect.poll(async () => (await api.product(EXTRA_PRODUCT.thermos)).active).toBe(true);
  await expect(row.getByText("скрыт", { exact: true })).toHaveCount(0);
  await expect.poll(() => chipCount(filterChip(page, "Скрытые"))).toBe(hiddenBefore);

  // Filter «Скрытые» lists only hidden products.
  await filterChip(page, "Скрытые").click();
  await expect(row).toHaveCount(0);
  await filterChip(page, "Все").click();

  // Archive → gone from the active list, present in «Архив», restore brings it back.
  await row.getByRole("button", { name: "Действия" }).click();
  await page.getByRole("menuitem", { name: "В архив" }).click();
  await expect(toast(page, "«E2E Термос» в архиве")).toBeVisible();
  await expect(row).toHaveCount(0);
  const archived = await api.raw("get", "/api/admin/products/archived");
  expect((archived.body as unknown as { id: string }[]).map((p) => p.id)).toContain(EXTRA_PRODUCT.thermos);

  await page.getByRole("button", { name: "Архив", exact: true }).click();
  await expect(row).toBeVisible();
  await row.getByRole("button", { name: "Восстановить" }).click();
  await expect(toast(page, "«E2E Термос» восстановлен")).toBeVisible();
  await expect(row).toHaveCount(0);
  await page.getByRole("button", { name: "Активные", exact: true }).click();
  await expect(row).toBeVisible();
  expect((await api.product(EXTRA_PRODUCT.thermos)).title).toBe("E2E Термос");

  const actions = (await api.audit(`&entityId=${EXTRA_PRODUCT.thermos}`)).map((e) => e.action);
  expect(actions.length).toBeGreaterThanOrEqual(4);
});

test("быстрая правка цены в списке: Enter сохраняет, Esc откатывает", async ({ page, api }) => {
  await page.goto("/products");
  const row = productRow(page, "E2E Термос");
  const before = (await api.product(EXTRA_PRODUCT.thermos)).priceMinor;

  // Esc: поле закрывается, цена не меняется.
  await row.getByRole("button", { name: "Цена: изменить" }).click();
  await row.getByLabel("Цена", { exact: true }).fill("9999");
  await page.keyboard.press("Escape");
  await expect(row.getByLabel("Цена", { exact: true })).toHaveCount(0);
  expect((await api.product(EXTRA_PRODUCT.thermos)).priceMinor).toBe(before);

  // Enter: сохранено, тост с «Отменить».
  await row.getByRole("button", { name: "Цена: изменить" }).click();
  await row.getByLabel("Цена", { exact: true }).fill("777");
  await page.keyboard.press("Enter");
  await expect(toast(page, "Цена «E2E Термос»")).toBeVisible();
  await expect.poll(async () => (await api.product(EXTRA_PRODUCT.thermos)).priceMinor).toBe(77700);
});

test("быстрая прибавка остатка спрашивает «Приход на склад» только про разницу и без закупки не пускает", async ({ page, api }) => {
  await page.goto("/products");
  const row = productRow(page, "E2E Термос");
  const before = (await api.product(EXTRA_PRODUCT.thermos)).stock;

  await row.getByRole("button", { name: "Остаток: изменить" }).click();
  const field = row.getByLabel("Остаток", { exact: true });
  await field.fill(String(before + 2));
  await field.press("Enter");

  const arrival = dialog(page, "Приход на склад");
  await expect(arrival.getByRole("heading", { name: "Откуда +2 шт?" })).toBeVisible();
  const purchase = arrival.getByLabel("Закупка за штуку, ₴", { exact: true });
  await purchase.fill("");
  await expect(arrival.getByRole("button", { name: "Добавить 2 шт" })).toBeDisabled();
  await expect(arrival.getByText("Впишите закупку за штуку")).toBeVisible();

  // «Отмена» — ничего не сохраняется.
  await arrival.getByRole("button", { name: "Отмена" }).click();
  await expect(arrival).toBeHidden();
  expect((await api.product(EXTRA_PRODUCT.thermos)).stock).toBe(before);

  await field.press("Enter");
  await arrival.getByLabel("Закупка за штуку, ₴", { exact: true }).fill("150");
  await arrival.getByRole("button", { name: "Добавить 2 шт" }).click();
  await expect(toast(page, `Остаток «E2E Термос»: ${before + 2} шт`)).toBeVisible();
  await expect.poll(async () => (await api.product(EXTRA_PRODUCT.thermos)).stock).toBe(before + 2);
  const actions = (await api.audit(`&entityId=${EXTRA_PRODUCT.thermos}`)).map((e) => e.action);
  expect(actions).toContain("STOCK_ARRIVAL");
});

test("на телефоне шторка «Остаток» уходит перед «Приход на склад», отмена возвращает её с тем же числом", async ({ page, api }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await page.goto("/products");
  const row = productRow(page, "E2E Термос");
  const before = (await api.product(EXTRA_PRODUCT.thermos)).stock;

  await row.getByRole("button", { name: "Остаток: изменить" }).click();
  const sheet = dialog(page, "Остаток · E2E Термос");
  await sheet.getByLabel("Остаток", { exact: true }).fill(String(before + 1));
  await sheet.getByRole("button", { name: "Сохранить" }).click();

  const arrival = dialog(page, "Приход на склад");
  await expect(sheet).toBeHidden();
  await arrival.getByRole("button", { name: "Отмена" }).click();
  await expect(arrival).toBeHidden();
  await expect(sheet.getByLabel("Остаток", { exact: true })).toHaveValue(String(before + 1));
  expect((await api.product(EXTRA_PRODUCT.thermos)).stock).toBe(before);
});

test("на телефоне убавка спрашивает причину поверх шторки, цена сохраняется из шторки", async ({ page, api }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await page.goto("/products");
  const row = productRow(page, "E2E Термос");
  const before = (await api.product(EXTRA_PRODUCT.thermos)).stock;
  expect(before).toBeGreaterThan(0);

  await row.getByRole("button", { name: "Остаток: изменить" }).click();
  const sheet = dialog(page, "Остаток · E2E Термос");
  await sheet.getByLabel("Остаток", { exact: true }).fill(String(before - 1));
  await sheet.getByRole("button", { name: "Сохранить" }).click();
  const reason = dialog(page, "Почему уменьшился остаток?");
  await expect(sheet).toBeHidden();
  await reason.getByRole("button", { name: "Отмена" }).click();
  await expect(sheet.getByLabel("Остаток", { exact: true })).toHaveValue(String(before - 1));

  await sheet.getByRole("button", { name: "Сохранить" }).click();
  await reason.getByRole("radio").first().check();
  await reason.getByRole("button", { name: "Сохранить" }).click();
  await expect.poll(async () => (await api.product(EXTRA_PRODUCT.thermos)).stock).toBe(before - 1);
  await expect(sheet).toBeHidden();

  await row.getByRole("button", { name: "Цена: изменить" }).click();
  const priceSheet = dialog(page, "Цена · E2E Термос");
  await priceSheet.getByLabel("Цена", { exact: true }).fill("555");
  await priceSheet.getByRole("button", { name: "Сохранить" }).click();
  await expect.poll(async () => (await api.product(EXTRA_PRODUCT.thermos)).priceMinor).toBe(55500);
  await expect(priceSheet).toBeHidden();
});
