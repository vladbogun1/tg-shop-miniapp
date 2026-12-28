/** Настройки → «Заказ без входа»: the main admin connects the shop's mailbox (fake mail server), then turns the orders on. */
import { letterTo } from "../lib/mailbox";
import { dialog, expect, test, toast } from "./fixtures";

test("почта магазина: неверный пароль не сохраняется, верный подключает, тестовое письмо уходит, отключение", async ({ page, api }, info) => {
  await api.raw("delete", "/api/admin/mail");
  await page.goto("/settings/guest");
  await expect(page.getByText("Почта не подключена, поэтому «Заказ без входа» включить нельзя.")).toBeVisible();
  await page.screenshot({ path: info.outputPath("empty.png"), fullPage: true });
  expect((await api.raw("put", "/api/admin/settings", { values: { "checkout.guestEnabled": true } })).status).toBe(400);

  await page.getByRole("textbox", { name: "Почта Gmail" }).fill("shop@example.test");
  await page.getByLabel("Пароль приложения").fill("wrong password");
  await page.getByRole("button", { name: "Проверить и сохранить" }).click();
  await expect(toast(page, /не приняла|не принял/i)).toBeVisible();
  expect((await api.raw("get", "/api/admin/mail")).body.configured).toBe(false);

  await page.getByLabel("Пароль приложения").fill("abcd efgh ijkl mnop");
  await page.getByRole("button", { name: "Проверить и сохранить" }).click();
  await expect(toast(page, "Почта подключена")).toBeVisible();
  await expect(page.getByText("shop@example.test").first()).toBeVisible();
  await page.screenshot({ path: info.outputPath("connected.png"), fullPage: true });

  await page.getByRole("button", { name: "Отправить тестовое письмо" }).click();
  await expect(toast(page, "Тестовое письмо отправлено на ящик магазина")).toBeVisible();
  await letterTo("shop@example.test", /\S/);

  await page.getByRole("button", { name: "Отключить" }).click();
  await dialog(page, "Отключить почту?").getByRole("button", { name: "Отключить" }).click();
  await expect(page.getByText("Почта не подключена, поэтому «Заказ без входа» включить нельзя.")).toBeVisible();
});
