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

test("маленький телефон с клавиатурой: при ответе на сообщение текст и «Отправить» видны", async ({ page }) => {
  await page.setViewportSize({ width: 375, height: 667 });
  await page.goto(`/orders/${ORDER.chat}?tab=chat`);
  const drawer = orderDrawer(page, ORDER.chat);
  const input = drawer.getByPlaceholder(/Сообщение клиенту/);
  await drawer.getByRole("button", { name: "Ответить" }).first().click();
  await input.fill(Array.from({ length: 8 }, (_, i) => `Строка ${i + 1}`).join("\n"));
  await input.focus();
  // The iPhone keyboard: the page keeps its height, only the visual viewport shrinks.
  await page.evaluate(() => {
    Object.defineProperty(window.visualViewport!, "height", { configurable: true, get: () => innerHeight - 260 });
    window.visualViewport!.dispatchEvent(new Event("resize"));
  });
  const bottom = async () => {
    const b = (await drawer.getByRole("button", { name: "Отправить" }).boundingBox())!;
    return b.y + b.height;
  };
  await page.waitForTimeout(600);
  await page.screenshot({ path: "test-results/chat-field-375-kb.png" });
  await expect.poll(bottom).toBeLessThanOrEqual(667 - 260);
  expect((await input.boundingBox())!.height).toBeGreaterThanOrEqual(40);

  await drawer.getByRole("button", { name: "Развернуть поле" }).click();
  await expect(input).toBeFocused();
  await expect.poll(bottom).toBeLessThanOrEqual(667 - 260);
  await drawer.getByRole("button", { name: "Свернуть поле" }).click();
  await expect(input).toBeFocused();
  await input.fill("");
});
