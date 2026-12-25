/**
 * Mini App, a REAL failed lazy chunk (the delivery step is loaded after the first one is on screen): the visitor has
 * typed the contacts, the chunk is dropped by the network. The page keeps the checkout (a stub instead of the step,
 * no Error Boundary), the "Refresh" banner does not cover the bottom bar, and everything fits a 320 px phone.
 */
import type { Page } from "@playwright/test";
import { expect, test } from "./fixtures.js";
import { MINIAPP_URL } from "../env.js";
import { newBuyerId } from "../lib/customer.js";
import { installTelegramStub } from "../lib/tg-stub.js";
import { addToCart } from "./miniapp-helpers.js";

test.use({ baseURL: MINIAPP_URL, viewport: { width: 320, height: 640 } });

async function blockLazyChunks(page: Page): Promise<void> {
  const initial = new Set(await page.evaluate(() => Array.from(document.scripts, (s) => s.src).filter(Boolean)));
  await page.route(/\/_next\/static\/chunks\/.*\.js(\?.*)?$/, (route) =>
    initial.has(route.request().url()) ? route.continue() : route.abort("failed"));
}

test("чанк кроку доставки не завантажився: форма на місці, плашка не закриває нижню панель (320 px)", async ({ page, context }) => {
  await installTelegramStub(context, newBuyerId());
  await page.goto("/");
  await addToCart(page, "E2E Кепка");
  await page.getByRole("link", { name: /Кошик/ }).click();
  await page.getByRole("button", { name: "Оформити" }).click();
  await expect(page.getByText("Крок 1/4")).toBeVisible();
  await page.waitForLoadState("networkidle");
  await blockLazyChunks(page);

  await page.getByRole("textbox", { name: "Прізвище", exact: true }).fill("Тест");
  await page.getByRole("textbox", { name: "Ім'я", exact: true }).fill("Покупець");
  await page.getByRole("textbox", { name: "Телефон" }).fill("971234567");
  await page.getByRole("button", { name: "Далі" }).click();

  const banner = page.getByRole("alert").filter({ hasText: "Сторінка застаріла" });
  await expect(banner).toBeVisible({ timeout: 20_000 });
  await expect(page.getByRole("alert").filter({ hasText: "Не вдалося завантажити частину сторінки" })).toBeVisible();
  await expect(page.getByText("Крок 2/4")).toBeVisible(); // the checkout screen is still there, not an error page
  await expect(page.getByRole("button", { name: "Далі" })).toBeDisabled(); // the step is missing: there is nothing to pass

  const b = (await banner.boundingBox())!;
  expect(b.x).toBeGreaterThanOrEqual(0);
  expect(b.x + b.width).toBeLessThanOrEqual(320);
  expect(b.y).toBeLessThan(200); // at the top: the fixed bar at the bottom stays free
  const bar = await page.getByRole("button", { name: /Далі|Назад/ }).last().boundingBox();
  if (bar) expect(b.y + b.height).toBeLessThanOrEqual(bar.y);
});
