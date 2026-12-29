/**
 * «Настройки → ФОПы» и строка «ФОП» в карточке заказа с двумя продавцами. Второй ФОП кладётся в базу напрямую
 * (кабинет НП через экран не добавить: ключ проверяет сама Новая Почта) и убирается после тестов.
 */
import { ADMIN } from "../env.js";
import { query } from "../lib/db";
import { CUSTOMER, ORDER, shortId } from "../lib/seed";
import { dialog, expect, openOrderFromBoard, orderDrawer, test, toast } from "../lib/test";
import { freshCode } from "../lib/totp";

const ID = "e2e0f0b0-0000-4000-8000-000000000001";
const SECOND = "E2E Второй";

test.beforeAll(async () => {
  await query("INSERT INTO np_accounts (id, name, key_source) VALUES (uuid_to_bin(?), ?, 'NONE')", [ID, SECOND]);
  await query("INSERT INTO sellers (id, name) VALUES (uuid_to_bin(?), ?)", [ID, SECOND]);
});

test.afterAll(async () => {
  await query("UPDATE orders SET seller_id = NULL, updated_at = updated_at WHERE seller_id = uuid_to_bin(?)", [ID]);
  await query("DELETE FROM sellers WHERE id = uuid_to_bin(?)", [ID]);
  await query("DELETE FROM np_accounts WHERE id = uuid_to_bin(?)", [ID]);
});

test("лимит года задаётся, деление по обороту с неготовым ФОПом не включить", async ({ page }) => {
  await page.goto("/settings/sellers");
  const card = page.getByRole("listitem").filter({ has: page.getByRole("heading", { name: SECOND }) });
  await expect(card).toContainText("Лимит года не задан");
  await expect(page.getByRole("radio", { name: /^Всегда основному/ })).toBeChecked();
  await expect(page.getByRole("radio", { name: /^По обороту/ })).toBeDisabled();

  await card.getByRole("button", { name: "Лимит и доля" }).click();
  const modal = dialog(page, `Лимит и доля «${SECOND}»`);
  await modal.getByLabel(/^Лимит дохода/).fill("сто");
  await expect(modal.getByText(/^Введите сумму/)).toBeVisible();
  await expect(modal.getByRole("button", { name: "Сохранить" })).toBeDisabled();
  await modal.getByLabel(/^Лимит дохода/).fill("1 000");
  await modal.getByLabel(/^Доход вне магазина/).fill("950");
  await modal.getByRole("button", { name: "Сохранить" }).click();
  await expect(toast(page, "Сохранено")).toBeVisible();
  await expect(card).toContainText("Осталось 50 ₴");
  await expect(card.getByRole("progressbar")).toHaveAttribute("aria-valuenow", "95");
});

test("заказ передаётся второму ФОПу из карточки, а потом всем списком обратно", async ({ page }) => {
  const drawer = await openOrderFromBoard(page, ORDER.approved, CUSTOMER.approved);
  await expect(drawer.getByText("ФОП: Основной")).toBeVisible();
  await drawer.getByRole("button", { name: "Сменить", exact: true }).click();
  await dialog(page, "Передать заказ другому ФОПу").getByRole("button", { name: "Передать" }).click();
  await expect(toast(page, "Заказ передан")).toBeVisible();
  await expect(orderDrawer(page, ORDER.approved).getByText(`ФОП: ${SECOND}`)).toBeVisible();

  await page.goto("/settings/sellers");
  const card = page.getByRole("listitem").filter({ has: page.getByRole("heading", { name: SECOND }) });
  await card.getByRole("button", { name: "Передать 1 заказ" }).click();
  const modal = dialog(page, `Передать заказы «${SECOND}»`);
  await modal.getByRole("button", { name: "Передать" }).click();
  await expect(modal).toContainText("«Основной» получил 1 заказ");
  await modal.getByRole("button", { name: "Готово" }).click();
  await expect(card.getByRole("button", { name: /^Передать/ })).toHaveCount(0);
  const rows = await query<{ n: number }>("SELECT COUNT(*) n FROM orders WHERE seller_id = uuid_to_bin(?)", [ID]);
  expect(Number(rows[0].n), shortId(ORDER.approved)).toBe(0);
});

test("касса: чужой текст вместо токена не принимается, ошибка видна в окне", async ({ page }) => {
  await page.goto("/settings/sellers");
  await page.getByRole("button", { name: `Касса: ${SECOND}` }).click();
  await page.getByRole("menuitem", { name: "Подключить свою кассу" }).click();
  const modal = dialog(page, `Касса «${SECOND}»`);
  await modal.getByLabel("Токен эквайринга monobank").fill("не токен");
  await expect(modal.getByRole("button", { name: "Подключить кассу" })).toBeDisabled();
  await modal.getByLabel("Ваш код из приложения").fill(await freshCode(ADMIN.totpSecret));
  await modal.getByRole("button", { name: "Подключить кассу" }).click();
  await expect(modal.getByRole("alert")).toContainText("не похоже на токен");
  await expect(modal.getByLabel("Ваш код из приложения")).toHaveValue("");
});
