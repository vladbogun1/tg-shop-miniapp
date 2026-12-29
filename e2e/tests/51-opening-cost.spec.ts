/**
 * «Закупка старых остатков»: goods bought before supplies existed. The archived ones count in the profit too, so they
 * are listed in their own block, and a cost is written only after its effect has been shown. Uses the seeded «E2E Термос»
 * (archived here and restored at the end); its lots are dropped first, because other specs may have priced them.
 */
import { query } from "../lib/db";
import { EXTRA_PRODUCT } from "../lib/seed";
import { dialog, expect, test } from "../lib/test";

const NAME = "E2E Термос";
const dropLots = () => query("DELETE FROM stock_lots WHERE product_id = UUID_TO_BIN(?)", [EXTRA_PRODUCT.thermos]);

test("остаток архивного товара виден отдельным блоком, закупка записывается после проверки", async ({ page, api }) => {
  const archived = `/api/admin/products/${EXTRA_PRODUCT.thermos}/archived`;
  await dropLots();
  expect((await api.raw("patch", archived, { archived: true })).status).toBe(200);
  try {
    await page.goto("/supplies?view=opening");
    // The seed has stock but no lots: the button creates them.
    await page.getByRole("button", { name: "Сверить партии со складом" }).click();
    await expect(page.getByText(/Проверено товаров: \d+/)).toBeVisible();

    const field = page.getByRole("form", { name: "В архиве" }).getByLabel(`Закупка за штуку: ${NAME}`);
    await field.fill("150");
    await page.getByRole("button", { name: "Проверить и записать" }).click();
    const sheet = dialog(page, "Записать закупку?");
    await sheet.getByRole("button", { name: "Записать", exact: true }).click();
    await expect(sheet).toBeHidden();

    await page.goto("/supplies?view=opening&cost=ALL");
    await expect(field).toHaveValue(/^150/);
    const costs = await query<{ cost: number }>("SELECT DISTINCT unit_cost_minor AS cost FROM stock_lots WHERE product_id = UUID_TO_BIN(?)", [EXTRA_PRODUCT.thermos]);
    expect(costs.map((c) => Number(c.cost))).toEqual([15000]);
  } finally {
    await dropLots();
    await api.raw("patch", archived, { archived: false });
  }
});
