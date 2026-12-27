/**
 * «Убрать» at a gift case whose prize is a discount (not a line of the order): the code stops working and another
 * case can be given. The order and the only prize of the silver case are created here, in the database.
 */
import { randomUUID } from "node:crypto";
import { query } from "../lib/db";
import { PRODUCT } from "../lib/seed";
import { dialog, expect, test } from "../lib/test";

/** New for each worker: a retry starts from an untouched order. */
const ID = randomUUID();
const CODE = `CASE${ID.slice(0, 6).toUpperCase()}`;
/** Marks the prize of this spec. */
const PRIZE_ORDER = 53;

test.beforeAll(async () => {
  await query(
    `INSERT INTO orders (id, subtotal_minor, discount_minor, total_minor, currency, customer_name, phone, status,
                                delivery_method, payment_option_id, payment_option_title, paid, prepayment_minor,
                                received_minor, source, gift_case_status, gift_case_opened_at, gift_tier, created_at)
     VALUES (UUID_TO_BIN(?), 34900, 0, 34900, 'UAH', 'Кейс Замінний', '+380000000053', 'APPROVED', 'PICKUP',
             UUID_TO_BIN('e2e0b001-0000-4000-8000-000000000002'), 'Оплата при получении', FALSE, 0, 0, 'ADMIN',
             'OPENED', NOW(), 'BRONZE', NOW())`,
    [ID]
  );
  await query(
    `INSERT INTO order_items (order_id, product_id, title_snapshot, price_minor_snapshot, quantity, gift, returned_qty, restocked_qty)
     VALUES (UUID_TO_BIN(?), UUID_TO_BIN(?), 'E2E Кепка', 34900, 1, FALSE, 0, 0)`,
    [ID, PRODUCT.cap]
  );
  await query(
    `INSERT INTO promo_codes (id, code, discount_percent, discount_amount_minor, max_uses, uses_count, active, expires_at, source, source_order_id)
     VALUES (UUID_TO_BIN(UUID()), ?, 0, 15000, 1, 0, TRUE, NOW() + INTERVAL 30 DAY, 'GIFT_CASE', UUID_TO_BIN(?))`,
    [CODE, ID]
  );
  await query(
    `INSERT INTO order_gift_cases (order_id, tier, kind, rarity, discount_amount_minor, promo_code)
     VALUES (UUID_TO_BIN(?), 'BRONZE', 'DISCOUNT', 'COMMON', 15000, ?)`,
    [ID, CODE]
  );
  await query(
    `INSERT INTO gift_case_items (tier, kind, discount_uah, rarity, weight, sort_order) VALUES ('SILVER', 'DISCOUNT', 250, 'COMMON', 1000000, ?)`,
    [PRIZE_ORDER]
  );
});

test.afterAll(async () => {
  await query("DELETE FROM gift_case_items WHERE sort_order = ?", [PRIZE_ORDER]);
});

test("кейс со скидкой убирают и выдают серебряный", async ({ page }) => {
  await page.goto(`/orders/${ID}`);
  const give = page.getByRole("button", { name: "Выдать кейс" });
  await expect(page.getByText(CODE)).toBeVisible();
  await expect(give).toHaveCount(0);

  await page.getByRole("button", { name: "Убрать кейс" }).click();
  const confirm = dialog(page, "Убрать кейс?");
  await expect(confirm).toContainText(CODE);
  await confirm.getByRole("button", { name: "Убрать", exact: true }).click();

  await expect(page.getByText(CODE)).toHaveCount(0);
  const [promo] = await query<{ active: number }>("SELECT active FROM promo_codes WHERE code = ?", [CODE]);
  expect(Number(promo.active)).toBe(0);

  await give.click();
  const grant = dialog(page, "Выдать кейс?");
  await grant.getByRole("radio", { name: /Серебряный/ }).click();
  await grant.getByRole("button", { name: /Выдать/ }).click();
  await expect(page.getByText(/Серебряный кейс · выпала скидка/)).toBeVisible();
});
