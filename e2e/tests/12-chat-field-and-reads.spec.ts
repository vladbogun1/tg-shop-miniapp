/**
 * Order chat: the reply field shows a long text whole and opens over the chat; «прочитано» is each admin's own, so a
 * chat a colleague has only read stays unread here, and a colleague's answer puts it out.
 */
import { query } from "../lib/db";
import { CUSTOMER, ORDER } from "../lib/seed";
import { expect, openOrderFromBoard, test } from "../lib/test";

const LONG = Array.from({ length: 6 }, (_, i) => `Строка ${i + 1} длинного ответа покупателю`).join("\n");

test("поле ответа растёт, разворачивается, Esc сначала сворачивает", async ({ page }) => {
  const drawer = await openOrderFromBoard(page, ORDER.chat, CUSTOMER.chat);
  await drawer.getByRole("button", { name: /^Чат/ }).click();
  const input = drawer.getByPlaceholder(/Сообщение клиенту/);
  const before = (await input.boundingBox())!.height;

  await input.fill(LONG);
  expect((await input.boundingBox())!.height).toBeGreaterThan(before + 60);
  // Six lines fit without scrolling inside the field.
  expect(await input.evaluate((el) => el.scrollHeight - el.clientHeight)).toBeLessThanOrEqual(1);
  const grown = (await input.boundingBox())!.height;

  await drawer.getByRole("button", { name: "Развернуть поле" }).click();
  await expect.poll(async () => (await input.boundingBox())!.height).toBeGreaterThan(grown + 60);
  await input.focus();
  await page.keyboard.press("Escape");
  await expect(drawer.getByRole("button", { name: "Развернуть поле" })).toBeVisible();
  await expect(input).toHaveValue(LONG);
  await input.fill("");
});

test("прочитал коллега — у меня чат остаётся непрочитанным, ответил — гаснет", async ({ page }) => {
  const order = ORDER.chat;
  const say = (sender: "CUSTOMER" | "ADMIN", text: string) =>
    query(
      `INSERT INTO order_messages (order_id, sender_type, sender_id, sender_name, type, text, created_at)
       VALUES (UUID_TO_BIN(?), ?, 77, 'Настя', 'TEXT', ?, NOW())`,
      [order, sender, text],
    );
  await say("CUSTOMER", "Є новини щодо посилки?");
  // What a colleague's visit leaves behind: the shared ✓✓ and their own mark, not mine.
  await query("UPDATE order_messages SET read_at = NOW() WHERE order_id = UUID_TO_BIN(?) AND sender_type = 'CUSTOMER'", [order]);
  await query(
    `INSERT INTO order_chat_reads (admin_id, order_id, last_message_id, read_at)
     SELECT 77, order_id, MAX(id), NOW() FROM order_messages WHERE order_id = UUID_TO_BIN(?) GROUP BY order_id`,
    [order],
  );

  await page.goto("/inbox");
  await expect(page.getByText("Є новини щодо посилки?")).toBeVisible();
  let drawer = await openOrderFromBoard(page, order, CUSTOMER.chat);
  await expect(drawer.getByRole("button", { name: /^Чат/ })).toHaveText(/Чат\s*\d+$/);

  await say("ADMIN", "Вже в дорозі");
  await page.goto("/inbox");
  await expect(page.getByRole("heading", { level: 1 }).first()).toBeVisible();
  await expect(page.getByText("Є новини щодо посилки?")).toHaveCount(0);
  drawer = await openOrderFromBoard(page, order, CUSTOMER.chat);
  await expect(drawer.getByRole("button", { name: /^Чат/ })).toHaveText(/Чат$/);
});
