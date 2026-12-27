/**
 * «Начальная себестоимость»: the old stock of an archived product counts in the «нет себестоимости» warning of the
 * metrics, so the screen lists it too — in its own block — and its cost can be saved. Uses the seeded «E2E Термос»
 * (archived here and restored at the end). Other specs price some of its units (32: «Приход на склад»), and one priced
 * lot makes the whole row «priced», so the cost is cleared here before the screen is checked.
 */
import { EXTRA_PRODUCT } from "../lib/seed";
import { expect, test } from "../lib/test";

test("остаток архивного товара виден отдельным блоком, себестоимость сохраняется", async ({ page, api }) => {
  const product = `/api/admin/products/${EXTRA_PRODUCT.thermos}/archived`;
  expect((await api.raw("patch", product, { archived: true })).status).toBe(200);
  try {
    await page.goto("/opening-cost");
    // The seed has stock but no lots: the button creates them.
    await page.getByRole("button", { name: "Выровнять партии со складом" }).click();
    await expect(page.getByText(/Проверено товаров: \d+/)).toBeVisible();
    const cleared = await api.raw("put", "/api/admin/costing/opening", { productId: EXTRA_PRODUCT.thermos, variantId: null, unitCostMinor: null });
    expect(cleared.status).toBe(200);
    await page.reload();
    const archive = page.getByRole("region", { name: "Товары в архиве" });
    const row = archive.locator("[data-opening-row]").filter({ hasText: "E2E Термос" });
    await expect(archive.getByRole("heading", { name: /В архиве — \d+ шт\./ })).toBeVisible();
    await expect(row.getByText("нет данных")).toBeVisible();

    await page.getByText(/Только без себестоимости/).click(); // show priced rows too, so the saved one stays on screen
    await row.getByLabel("Себестоимость за штуку, ₴").fill("150");
    await row.getByRole("button", { name: "Сохранить" }).click();
    await expect(row.getByText("150 ₴")).toBeVisible();
  } finally {
    await api.raw("put", "/api/admin/costing/opening", { productId: EXTRA_PRODUCT.thermos, variantId: null, unitCostMinor: null });
    await api.raw("patch", product, { archived: false });
  }
});
