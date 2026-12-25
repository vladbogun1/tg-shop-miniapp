/**
 * Version-skew recovery with a REAL failed chunk (not an artificial event): the network drops the lazy chunk of
 * the courier form, Turbopack retries and rejects with ChunkLoadError, and the page must
 *  - on a clean page: reload itself once (the visitor has entered nothing);
 *  - once the visitor has typed something: keep the page AND the typed value (the lazy component is replaced by a stub
 *    inside the form, the Error Boundary is never reached) and offer a "Refresh" banner instead.
 * (packages/core/src/chunk-recovery.ts, packages/ui/src/chunk-stub.tsx.)
 */
import type { Page } from "@playwright/test";
import { expect, test } from "./fixtures.js";
import { SITE_URL } from "../env.js";
import { newBuyerId } from "../lib/customer.js";
import { addToCartFromProduct, siteLogin } from "./site-helpers.js";

test.use({ baseURL: SITE_URL });

/** Opens the checkout, waits for hydration and from now on drops every JS chunk the HTML did not bring (= the lazy ones). */
async function checkoutWithLazyChunksBlocked(page: Page): Promise<{ blocked: () => number }> {
  await addToCartFromProduct(page, "e2e-kepka");
  await page.goto("/checkout");
  await page.waitForLoadState("networkidle");
  const initial = new Set(await page.evaluate(() => Array.from(document.scripts, (s) => s.src).filter(Boolean)));
  let blocked = 0;
  await page.route(/\/_next\/static\/chunks\/.*\.js(\?.*)?$/, (route) => {
    if (initial.has(route.request().url())) return route.continue();
    blocked++;
    return route.abort("failed");
  });
  await page.evaluate(() => ((window as unknown as { __alive: boolean }).__alive = true));
  return { blocked: () => blocked };
}

/** The marker survives only while it is the same document; a reload in flight destroys the context, which also means "not alive". */
const alive = (page: Page) =>
  page.evaluate(() => (window as unknown as { __alive?: boolean }).__alive === true).catch(() => false);

test("чанк ленивої форми не завантажився, сторінка чиста: вона сама перезавантажується", async ({ page, context, clientIp }) => {
  await siteLogin(context, newBuyerId(), clientIp);
  const net = await checkoutWithLazyChunksBlocked(page);
  await page.getByRole("tab", { name: /Кур'єр/ }).click();
  await expect.poll(() => alive(page), { timeout: 20_000 }).toBe(false); // a new document: the marker is gone
  expect(net.blocked()).toBeGreaterThan(0);
  await expect(page.getByRole("tablist", { name: "Спосіб доставки" })).toBeVisible();
});

test("чанк ленивої форми не завантажився, покупець уже щось ввів: замість перезавантаження — плашка «Оновити»", async ({ page, context, clientIp }) => {
  await siteLogin(context, newBuyerId(), clientIp);
  const net = await checkoutWithLazyChunksBlocked(page);
  await page.getByRole("textbox", { name: "Телефон" }).fill("0971234567");
  await page.getByRole("tab", { name: /Кур'єр/ }).click();
  const banner = page.getByRole("alert").filter({ hasText: "Сторінка застаріла" });
  await expect(banner).toBeVisible({ timeout: 20_000 });
  await expect(page.getByRole("alert").filter({ hasText: "Не вдалося завантажити частину сторінки" })).toBeVisible();
  expect(net.blocked()).toBeGreaterThan(0);
  expect(await alive(page)).toBe(true);
  await expect(page.getByRole("textbox", { name: "Телефон" })).toHaveValue(/0971234567|097 123 45 67|\+38/); // the form survived
});
