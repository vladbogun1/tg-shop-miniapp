/** Чат заказа в Mini App и на сайте: реквизиты копируются нажатием, товар и заказ открываются, «Ответить» работает. */
import type { Locator, Page } from "@playwright/test";
import { expect, test } from "./fixtures.js";
import { MINIAPP_URL, SITE_URL } from "../env.js";
import { copied, watchClipboard } from "../lib/copied.js";
import { adminSays, insertOrder, newBuyerId } from "../lib/customer.js";
import { query } from "../lib/db.js";
import { CARD, IBAN, requisites, TTN } from "../lib/requisites.js";
import { installTelegramStub } from "../lib/tg-stub.js";
import { siteLogin } from "./site-helpers.js";

async function checkMessage(page: Page, orderShort: string) {
  await page.getByRole("button", { name: "Скопіювати: IBAN" }).click();
  await page.getByRole("button", { name: "Скопіювати: Картка" }).click();
  await page.getByRole("button", { name: "Скопіювати: ТТН" }).click();
  await page.getByRole("button", { name: "Скопіювати: Отримувач" }).click();
  expect(await copied(page)).toEqual([IBAN, CARD, TTN, "ФОП Тестовий Отримувач"]);
  await expect(page.getByText("Скопійовано").first()).toBeVisible();
  await expect(page.locator('[data-analytics="chat-track"]')).toHaveAttribute("href", new RegExp(TTN));
  await expect(page.locator('[data-analytics="chat-link"]')).toHaveAttribute("href", "https://t.me/example");
  await expect(page.locator('[data-analytics="chat-order"]')).toHaveText(orderShort);
  // Карточка товара: название и цена, а не голая ссылка.
  await expect(page.getByRole("link", { name: /E2E Кепка/ }).filter({ hasText: "349" })).toBeVisible();
}

async function replyAndCheck(scope: Page | Locator, box: Locator, orderId: string) {
  await scope.getByRole("button", { name: "Відповісти" }).first().click();
  await expect(scope.getByRole("button", { name: "Скасувати відповідь" })).toBeVisible();
  await box.fill("Оплатив, дякую");
  await scope.getByRole("button", { name: "Надіслати" }).click();
  await expect(box).toHaveValue("");
  await expect(scope.getByRole("button", { name: "Скасувати відповідь" })).toBeHidden();
  const rows = await query<{ id: number; reply: number | null }>(
    "SELECT id, reply_to_message_id AS reply FROM order_messages WHERE order_id = UUID_TO_BIN(?) ORDER BY id",
    [orderId],
  );
  expect(rows).toHaveLength(2);
  expect(rows[1].reply).toBe(rows[0].id);
}

test("Mini App: реквізити копіюються, посилання й замовлення відкриваються, відповідь зберігається", async ({ page, context }) => {
  const buyer = newBuyerId();
  const order = await insertOrder({ buyer, status: "APPROVED" });
  await adminSays(order.id, requisites(order.shortId));
  await watchClipboard(context);
  await installTelegramStub(context, buyer);

  await page.goto(`${MINIAPP_URL}/account/orders/${order.id}/chat`);
  await checkMessage(page, order.shortId);
  await replyAndCheck(page, page.getByRole("textbox", { name: "Повідомлення…" }), order.id);
  await page.locator('[data-analytics="chat-order"]').click();
  await expect(page).toHaveURL(new RegExp(`/account/orders/${order.id}$`));
});

test("Сайт: реквізити копіюються, посилання й замовлення відкриваються, відповідь зберігається", async ({ page, context, clientIp }) => {
  const buyer = newBuyerId();
  const order = await insertOrder({ buyer, status: "APPROVED" });
  await adminSays(order.id, requisites(order.shortId));
  await watchClipboard(context);
  await siteLogin(context, buyer, clientIp);

  await page.goto(`${SITE_URL}/account/orders/${order.id}`);
  const chat = page.getByRole("region", { name: "Чат із магазином" });
  await expect(chat.getByText("У мережі")).toBeVisible();
  await checkMessage(page, order.shortId);
  await replyAndCheck(chat, chat.getByRole("textbox", { name: /^Повідомлення…/ }), order.id);
});
