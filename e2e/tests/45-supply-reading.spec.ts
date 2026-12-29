/**
 * «Поставки» from a screenshot: upload → two independent readings → questions answered by buttons → the order is fixed
 * and the new goods appear hidden, with no stock. Then what goes wrong: the same screenshot twice, readers that disagree,
 * a model that fails, the function switched off, an admin without «Финансы».
 *
 * The model is lib/fake-ai.mjs (three goods, the shop has the first); the files go to the MinIO of the stack.
 */
import { pageAs, removePlainAdmin, signInPlainAdmin } from "../lib/ai-admin";
import { query } from "../lib/db";
import { screenshotPng } from "../lib/png";
import { PREORDER } from "../lib/seed";
import { NO_S3, answerAll, choose, clearReading, fakeAi, fillInPlace, lookAll, readScreenshot, readingDone, settings, step, tab } from "../lib/supplies";
import { dialog, expect, test, toast } from "../lib/test";

const WIDTHS = [320, 360, 390, 768, 1024, 1280, 1440];
const CATEGORY = "e2e-aksessuary";
const NEW = ["E2E Кабель оплётка", "E2E Коврик туманность"];

const newProducts = () => query<{ title: string; active: number; stock: number }>("SELECT title, active, stock FROM products WHERE title IN (?, ?)", NEW);

test.beforeEach(async ({ api }) => {
  await clearReading();
  await query("DELETE FROM products WHERE title IN (?, ?)", NEW);
  await fakeAi("reset");
  await settings(api, { "ai.feature.supply": true, "ai.feature.card": true, "ai.dayLimitCents": null });
});

test.afterAll(async () => {
  await clearReading();
  await query("DELETE FROM products WHERE title IN (?, ?)", NEW);
  await removePlainAdmin();
});

test("скрин → чтение → вопросы → заказ зафиксирован: новые товары скрыты, склад прежний", async ({ page }) => {
  test.skip(NO_S3, "нужен MinIO стека");
  test.setTimeout(120_000);
  await fakeAi("mode", { card: { category: CATEGORY } });
  const id = await readScreenshot(page);
  await readingDone(page);
  await expect(page.locator("h1")).toBeVisible();
  for (const title of [PREORDER.productTitle, ...NEW]) await expect(page.getByText(title).first()).toBeVisible();

  // The page can be left at any time: everything is on the server.
  await page.goto("/supplies?task=WAITING");
  await page.locator(`a[href="/supplies/${id}"]`).first().click();
  await page.waitForURL(new RegExp(`/supplies/${id}$`));

  await answerAll(page);
  await tab(page, /^Деньги/).click();
  await fillInPlace(page, "Курс CNY", "6");
  const freight = page.locator("section").filter({ has: page.getByRole("heading", { name: "Международная доставка" }) });
  await choose(page, freight.locator('button[aria-haspopup="listbox"]'), "Бесплатная");
  await lookAll(page, 3);
  await step(page, "Зафиксировать заказ").click();
  await expect(toast(page, "Заказ зафиксирован")).toBeVisible({ timeout: 30_000 });

  const made = await newProducts();
  expect(made.map((p) => p.title).sort()).toEqual([...NEW].sort());
  expect(made.every((p) => !p.active && p.stock === 0), "новые товары скрыты, без остатка").toBe(true);

  // The same picture again: no second supply.
  await page.goto("/supplies/new");
  await page.locator('input[type="file"]').first().setInputFiles({ name: "again.png", mimeType: "image/png", buffer: screenshotPng() });
  await step(page, /^Прочитать 1/).click({ timeout: 30_000 });
  await expect(toast(page, `Эти скрины уже есть в поставке №${id}`)).toBeVisible();
  await expect(page).toHaveURL(new RegExp(`/supplies/${id}$`));
});

test("чтения разошлись в количестве — вопрос, а не догадка", async ({ page }) => {
  test.skip(NO_S3, "нужен MinIO стека");
  await fakeAi("mode", { doubt: true });
  await readScreenshot(page);
  await readingDone(page);
  const asked = await answerAll(page);
  expect(asked.some((q) => /колич|сколько|шт/i.test(q)), asked.join(" | ")).toBe(true);
});

test("экраны сверки на 7 ширинах: без бокового скролла", async ({ page }) => {
  test.skip(NO_S3, "нужен MinIO стека");
  test.setTimeout(120_000);
  const id = await readScreenshot(page);
  await readingDone(page);
  for (const w of WIDTHS) {
    await page.setViewportSize({ width: w, height: 900 });
    for (const at of [`/supplies/${id}`, `/supplies/${id}?tab=money`, `/supplies/${id}?tab=docs`, "/supplies", "/supplies/new", "/supplies?view=demand"]) {
      await page.goto(at);
      await expect(page.getByRole("main")).toContainText(/\S{3,}/);
      await page.waitForLoadState("networkidle");
      expect(await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth), `${at} @${w}`).toBeLessThanOrEqual(0);
    }
  }
});

test("модель не ответила: понятная причина и «Перечитать», второе чтение доходит до конца", async ({ page }) => {
  test.skip(NO_S3, "нужен MinIO стека");
  test.setTimeout(150_000);
  await fakeAi("mode", { mode: "bad" });
  await readScreenshot(page);
  const again = page.getByRole("button", { name: "Перечитать", exact: true });
  await expect(again).toBeVisible({ timeout: 90_000 });
  await fakeAi("mode", { mode: "normal" });
  await again.click();
  const confirm = dialog(page, "Перечитать скрины?");
  if (await confirm.isVisible()) await confirm.getByRole("button", { name: "Перечитать" }).click();
  await expect(page.getByText(NEW[0]).first()).toBeVisible({ timeout: 60_000 });
});

test("чтение выключено в настройках: скрин сохранён, причина названа, строки можно вписать", async ({ page, api }) => {
  test.skip(NO_S3, "нужен MinIO стека");
  await settings(api, { "ai.feature.supply": false });
  await readScreenshot(page);
  await expect(page.getByText(/чтение накладных выключены в настройках/)).toBeVisible({ timeout: 30_000 });
  await expect(step(page, "Добавить товары")).toBeVisible();
});

test("без скринов: первая строка вписана руками", async ({ page }) => {
  await page.goto("/supplies/new");
  await page.getByRole("button", { name: "Скринов нет, введу вручную" }).click();
  await page.getByLabel("Товар", { exact: true }).fill(PREORDER.productTitle);
  await page.getByLabel("Сколько штук").fill("3");
  await page.getByLabel("Цена за штуку").fill("12,5");
  await page.getByRole("button", { name: "Создать поставку" }).click();
  await page.waitForURL(/\/supplies\/\d+$/);
  await expect(page.getByRole("button", { name: /^Количество: 3\. Изменить/ })).toBeVisible();
  await expect(page.getByRole("button", { name: /^Цена закупки: .*12,50?\. Изменить/ })).toBeVisible();
});

test("админ без «Финансов» читает скрин и видит количества, но не закупку", async ({ browser }) => {
  test.skip(NO_S3, "нужен MinIO стека");
  const page = await pageAs(browser, await signInPlainAdmin(), { width: 1440, height: 900 });
  try {
    await readScreenshot(page);
    await readingDone(page);
    await expect(page.getByText(NEW[0]).first()).toBeVisible();
    await expect(page.getByRole("button", { name: /^Количество: 3\. Изменить/ })).toBeVisible();
    await expect(page.getByText(/Цена закупки/)).toHaveCount(0);
    await expect(page.getByRole("main")).not.toContainText(/12,50|167,50/);
  } finally {
    await page.context().close();
  }
});

test("скрин уходит на сервер: процент виден, «Прочитать» ждёт", async ({ page }) => {
  test.skip(NO_S3, "нужен MinIO стека");
  await page.route("**/api/admin/ai/files", async (route) => {
    if (route.request().method() !== "POST") return route.continue();
    await new Promise((r) => setTimeout(r, 2000));
    await route.continue();
  });
  await page.goto("/supplies/new");
  await page.locator('input[type="file"]').first().setInputFiles(["1.png", "2.png"].map((name) => ({ name, mimeType: "image/png", buffer: screenshotPng() })));
  await expect(page.getByText(/^\d+\s?%$/).first()).toBeVisible();
  await expect(step(page, "Загружаем скрины")).toBeDisabled();
  await expect(step(page, /^Прочитать \d/)).toBeEnabled({ timeout: 30_000 });
});
