/**
 * Mini App: the names of the payment options follow the interface language also on a direct load of /checkout.
 * The first render (and so the first request) uses the fallback Ukrainian; the answer must not stay in the cache
 * once the real language is applied.
 */
import type { Page } from "@playwright/test";
import { expect, test } from "./fixtures.js";
import { MINIAPP_URL } from "../env.js";
import { newBuyerId } from "../lib/customer.js";
import { query } from "../lib/db.js";
import { installTelegramStub } from "../lib/tg-stub.js";
import { addToCart } from "./miniapp-helpers.js";

test.use({ baseURL: MINIAPP_URL });

// «Предоплата 100 ₴» is not clicked by name in other specs; the translation exists only while this one runs.
// Its source text is Russian, so «ru» shows the title as stored.
const OPTION = "e2e0b001-0000-4000-8000-000000000002";
const SOURCE_TITLE = "Предоплата 100 ₴";
const EN_TITLE = "Prepayment 100 (e2e en)";

const clean = () =>
  query("DELETE FROM content_translations WHERE entity_type = 'PAYMENT_OPTION' AND entity_id = UUID_TO_BIN(?)", [OPTION]);

test.beforeAll(async () => {
  await clean();
  // The server shows a translation only while its source_hash matches the current source.
  await query(
    "INSERT INTO content_translations (entity_type, entity_id, field, locale, text, source_hash, origin, updated_by) " +
      "SELECT 'PAYMENT_OPTION', id, 'title', 'en', ?, SHA2(title, 256), 'MANUAL', 1 FROM payment_options WHERE id = UUID_TO_BIN(?)",
    [EN_TITLE, OPTION],
  );
});

test.afterAll(async () => {
  await clean();
});

const EN = { last: "Last name", first: "First name", phone: "Phone", next: "Next", pickup: /pickup/i, payment: "Step 3/4" };
const RU = { last: "Фамилия", first: "Имя", phone: "Телефон", next: "Далее", pickup: /Самовывоз/, payment: "Шаг 3/4" };

async function toPayment(page: Page, t: typeof RU) {
  await page.getByRole("textbox", { name: t.last, exact: true }).fill("Тест");
  await page.getByRole("textbox", { name: t.first, exact: true }).fill("Покупець");
  await page.getByRole("textbox", { name: t.phone }).fill("971234567");
  await page.getByRole("button", { name: t.next }).click();
  await page.getByRole("tab", { name: t.pickup }).click();
  await page.getByRole("button", { name: t.next }).click();
  await expect(page.getByText(t.payment)).toBeVisible();
}

test("прямий /checkout іншою мовою і зміна мови: назви оплати тією ж мовою", async ({ page, context }) => {
  await installTelegramStub(context, newBuyerId());
  await page.goto("/");
  // The server copy of the cart must be saved before the reload, or it replaces the local one with an empty.
  const saved = page.waitForResponse((r) => r.url().includes("/api/me/cart") && r.request().method() === "PUT");
  await addToCart(page, "E2E Кепка");
  await saved;

  // Saved choice «en», then a full load of /checkout: the first render still asks in Ukrainian.
  await page.evaluate(() => window.localStorage.setItem("locale", "en"));
  await page.goto("/checkout");
  await toPayment(page, EN);
  await expect(page.getByRole("button", { name: new RegExp("Prepayment 100 \\(e2e en\\)") })).toBeVisible();
  await expect(page.getByText(SOURCE_TITLE)).toHaveCount(0);

  // Switch to Russian without a reload (the query cache stays alive) and come to checkout again.
  await page.goBack();
  await page.getByRole("link", { name: /Account/ }).click();
  await page.getByRole("button", { name: "Русский" }).click();
  await page.getByRole("link", { name: /Корзина/ }).click();
  await page.getByRole("button", { name: "Оформить", exact: true }).click();
  await expect(page.getByText("Шаг 1/4")).toBeVisible();
  await toPayment(page, RU);
  await expect(page.getByRole("button", { name: new RegExp(SOURCE_TITLE) })).toBeVisible();
  await expect(page.getByText(EN_TITLE)).toHaveCount(0);
});
