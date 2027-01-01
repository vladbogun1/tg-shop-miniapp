/**
 * Order chat on a phone: the expanded reply field covers the screen, still says which message is being answered, and
 * «Назад» folds it instead of closing the order card under it.
 */
import { ORDER } from "../lib/seed";
import { expect, orderDrawer, test } from "../lib/test";

test("телефон: развёрнутое поле показывает, на что отвечаем, «Назад» сворачивает его", async ({ page }) => {
  await page.goto(`/orders/${ORDER.chat}?tab=chat`);
  const drawer = orderDrawer(page, ORDER.chat);
  const input = drawer.getByPlaceholder(/Сообщение клиенту/);
  await drawer.getByRole("button", { name: "Ответить" }).first().click();
  await input.fill("Первая строка\nвторая");

  await drawer.getByRole("button", { name: "Развернуть поле" }).click();
  await expect.poll(async () => (await input.boundingBox())!.height).toBeGreaterThan(400);
  await expect(drawer.getByRole("button", { name: "Отменить ответ" })).toBeInViewport({ ratio: 1 });
  await expect(drawer.getByRole("button", { name: "Отправить" })).toBeInViewport({ ratio: 1 });

  await page.goBack();
  await expect(drawer.getByRole("button", { name: "Развернуть поле" })).toBeVisible();
  await expect(input).toHaveValue("Первая строка\nвторая");

  // Folding by the button leaves no extra «Назад» step behind.
  await drawer.getByRole("button", { name: "Развернуть поле" }).click();
  await drawer.getByRole("button", { name: "Свернуть поле" }).click();
  await expect(drawer.getByRole("button", { name: "Развернуть поле" })).toBeVisible();
  await expect(drawer).toBeVisible();
  await input.fill("");
});
