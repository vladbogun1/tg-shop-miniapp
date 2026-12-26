/**
 * History of an order's goods (V107): «Заменить» swaps the line in one step and leaves the old product struck
 * through under the new one; «Убрать» puts it into «Убрано из заказа». The order is created here, in the
 * database: no other spec sees it.
 */
import { query } from "../lib/db";
import { PRODUCT } from "../lib/seed";
import { dialog, expect, test } from "../lib/test";

const ID = "e2e00052-0000-4000-8000-000000000052";

test.beforeAll(async () => {
  await query(
    `INSERT IGNORE INTO orders (id, subtotal_minor, discount_minor, total_minor, currency, customer_name, phone, status,
                                delivery_method, payment_option_id, payment_option_title, paid, prepayment_minor,
                                received_minor, source, created_at)
     VALUES (UUID_TO_BIN(?), 69800, 0, 69800, 'UAH', 'Назар Замінний', '+380000000052', 'NEW', 'PICKUP',
             UUID_TO_BIN('e2e0b001-0000-4000-8000-000000000002'), 'Оплата при получении', FALSE, 0, 0, 'ADMIN', NOW())`,
    [ID]
  );
  const [row] = await query<{ n: number }>("SELECT COUNT(*) AS n FROM order_items WHERE order_id = UUID_TO_BIN(?)", [ID]);
  if (Number(row?.n) > 0) return;
  await query(
    `INSERT INTO order_items (order_id, product_id, title_snapshot, price_minor_snapshot, quantity, gift, returned_qty, restocked_qty)
     VALUES (UUID_TO_BIN(?), UUID_TO_BIN(?), 'E2E Кепка', 34900, 1, FALSE, 0, 0),
            (UUID_TO_BIN(?), UUID_TO_BIN(?), 'E2E Носки', 34900, 1, FALSE, 0, 0)`,
    [ID, PRODUCT.cap, ID, PRODUCT.socks]
  );
});

test("замена и удаление: прежние товары остаются зачёркнутыми, итог пересчитан", async ({ page, api }) => {
  await page.goto(`/orders/${ID}`);
  await page.getByRole("button", { name: "Заменить", exact: true }).first().click();

  const replace = dialog(page, "Заменить товар");
  await replace.getByRole("textbox").first().fill("Рюкзак");
  await replace.getByRole("button", { name: /E2E Рюкзак городской/ }).click();
  await replace.getByRole("button", { name: "Нет в наличии" }).click();
  await replace.getByRole("button", { name: "Заменить", exact: true }).click();
  await expect(replace).toBeHidden();

  const branches = page.locator("[data-branches]");
  await expect(branches.first()).toContainText("Вместо:");
  await expect(branches.first().locator("del").first()).toHaveText("E2E Кепка");
  await expect(branches.first()).toContainText("нет в наличии");

  // The socks go for good. The backpack came as a replacement, so «Это замена?» is not asked.
  await page.getByRole("button", { name: "Убрать", exact: true }).first().click();
  const remove = dialog(page, "Убрать позицию");
  await expect(remove.getByText("Это замена?")).toHaveCount(0);
  await remove.getByRole("button", { name: "Убрать", exact: true }).click();
  await expect(remove).toBeHidden();
  await expect(page.getByText("Убрано из заказа: 1")).toBeVisible();

  const order = await api.order(ID);
  expect(order.items.map((i) => i.title)).toEqual(["E2E Рюкзак городской"]);
  expect(order.totalMinor).toBe(129900);

  await page.getByRole("button", { name: "Скрыть изменения" }).click();
  await expect(page.getByText("Убрано из заказа: 1")).toHaveCount(0);
});
