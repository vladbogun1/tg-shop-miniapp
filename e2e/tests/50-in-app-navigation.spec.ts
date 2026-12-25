/**
 * Переход ВНУТРИ приложения (без перезагрузки): в Next 16 адрес меняется после рендера, поэтому экран, читавший
 * window.location при создании состояния, видел прежний адрес. Экраны берут адрес у маршрутизатора (useSearchParams).
 */
import { METRICS_USER } from "../lib/seed";
import { expect, test } from "../lib/test";

test("Ctrl+K → покупатель: список открыт с поиском по нему; чужой ?q= с другого экрана не переносится", async ({ page }) => {
  await page.goto("/reviews?q=abc");
  await expect(page.getByRole("heading", { name: "Отзывы", level: 1 })).toBeVisible();

  // Обычный переход по меню: «Покупатели» без чужого фильтра.
  await page.getByRole("link", { name: "Покупатели" }).first().click();
  await expect(page.getByRole("heading", { name: "Покупатели", level: 1 })).toBeVisible();
  await expect(page.getByPlaceholder("Поиск: имя, @username, ID")).toHaveValue("");

  // Палитра: выбор покупателя ведёт на /users?q=<id> и ставит поиск (без перезагрузки страницы).
  await page.keyboard.press("Control+k");
  await page.getByPlaceholder("Раздел, заказ, товар или покупатель").fill(METRICS_USER.yaryna.username);
  await page.getByRole("option", { name: new RegExp(METRICS_USER.yaryna.name) }).first().getByRole("button").click();
  await expect(page.getByPlaceholder("Поиск: имя, @username, ID")).toHaveValue(String(METRICS_USER.yaryna.id));
  await expect(page.locator("table.data-table tbody tr")).toHaveCount(1);
});
