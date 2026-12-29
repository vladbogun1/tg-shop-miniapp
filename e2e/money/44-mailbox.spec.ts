/** Настройки → «Заказ без входа»: the main admin connects the shop's mailbox (fake mail server), then turns the orders on. */
import { brevoQuota, letterTo, lettersVia, resendQuota, resendUsed } from "../lib/mailbox";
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

test("Resend: неверный ключ не сохраняется, письма идут через него, при исчерпанном лимите админка это показывает", async ({ page, api }, info) => {
  const shop = "resend-shop@example.test";
  await resendQuota("off");
  await resendUsed(62);
  expect((await api.raw("put", "/api/admin/mail", { address: shop, password: "abcdefghijklmnop" })).status).toBe(200);
  await api.raw("delete", "/api/admin/mail/relays/RESEND");
  await page.goto("/settings/guest");

  await page.getByRole("button", { name: "Подключить Resend" }).click();
  const address = page.getByRole("textbox", { name: "Адрес отправителя" });
  const key = page.getByLabel("Ключ API Resend");
  const save = page.getByRole("button", { name: "Проверить и подключить" });
  await address.fill("orders@mail.example.test");
  await key.fill("wrong_key");
  await save.click();
  await expect(toast(page, /не принял ключ/)).toBeVisible();
  await address.fill("orders@unverified.test");
  await key.fill("re_e2e_key");
  await save.click();
  await expect(toast(page, /не разрешает писать/)).toBeVisible();
  expect((await api.raw("get", "/api/admin/mail")).body.relays).toEqual([]);
  await page.screenshot({ path: info.outputPath("resend-form.png"), fullPage: true });

  await address.fill("orders@mail.example.test");
  await save.click();
  await expect(page.getByText("Работает", { exact: true })).toBeVisible();
  expect(await lettersVia(shop, "resend")).toBe(1);
  await expect(page.getByText("Сегодня отправлено 63 из 100 писем")).toBeVisible();
  await expect(page.getByText(/Лимит близко/)).toHaveCount(0);
  await page.screenshot({ path: info.outputPath("resend-connected.png"), fullPage: true });
  await resendUsed(83);
  await page.getByRole("button", { name: "Отправить тестовое письмо" }).click();
  await expect(page.getByText(/Лимит близко, осталось 16\./)).toBeVisible();
  await page.screenshot({ path: info.outputPath("resend-near.png"), fullPage: true });

  await resendQuota("on");
  await page.getByRole("button", { name: "Отправить тестовое письмо" }).click();
  await expect(page.getByText("Лимит исчерпан", { exact: true })).toBeVisible();
  await expect(page.getByText(/Лимит близко/)).toHaveCount(0);
  await page.screenshot({ path: info.outputPath("resend-quota.png"), fullPage: true });
  const close = page.getByRole("button", { name: "Закрыть уведомление" });
  await expect(async () => {
    if (await close.count()) await close.first().click({ timeout: 1000 });
    expect(await close.count()).toBe(0);
  }).toPass();
  await page.setViewportSize({ width: 360, height: 780 });
  await page.getByText("Лимит исчерпан", { exact: true }).scrollIntoViewIfNeeded();
  expect(await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth)).toBeLessThanOrEqual(0);
  await page.screenshot({ path: info.outputPath("resend-quota-360.png") });
  await page.setViewportSize({ width: 1280, height: 800 });
  await resendQuota("off");

  await page.getByRole("button", { name: "Отключить Resend" }).click();
  await dialog(page, "Отключить Resend?").getByRole("button", { name: "Отключить" }).click();
  await expect(page.getByRole("button", { name: "Подключить Resend" })).toBeVisible();
  await page.getByRole("button", { name: "Отправить тестовое письмо" }).click();
  await expect.poll(() => lettersVia(shop, "smtp")).toBe(1);
  await api.raw("delete", "/api/admin/mail");
});

test("Brevo: подключается вторым, берёт письма при исчерпанном Resend, после него почта магазина", async ({ page, api }, info) => {
  const shop = "brevo-shop@example.test";
  const customer = "brevo-customer@example.test";
  await resendQuota("off");
  await brevoQuota("off");
  expect((await api.raw("put", "/api/admin/mail", { address: shop, password: "abcdefghijklmnop" })).status).toBe(200);
  await api.raw("delete", "/api/admin/mail/relays/BREVO");
  expect((await api.raw("put", "/api/admin/mail/relays/RESEND", { address: "orders@mail.example.test", key: "re_e2e_key" })).status).toBe(200);
  await page.goto("/settings/guest");

  await page.getByRole("button", { name: "Подключить Brevo" }).click();
  const address = page.getByRole("textbox", { name: "Адрес отправителя" });
  const save = page.getByRole("button", { name: "Проверить и подключить" });
  await address.fill("orders@unverified.test");
  await page.getByLabel("Ключ API Brevo").fill("xkeysib-e2e");
  await save.click();
  await expect(toast(page, /Brevo не разрешает писать/)).toBeVisible();
  expect(await lettersVia(shop, "brevo")).toBe(0);
  await page.screenshot({ path: info.outputPath("brevo-form.png"), fullPage: true });
  await address.fill("orders@mail2.example.test");
  await save.click();
  await expect(page.getByText("Сегодня отправлено 1 из 300 писем")).toBeVisible();
  expect(await lettersVia(shop, "brevo")).toBe(1);

  await page.getByRole("textbox", { name: "Кому отправить пробное письмо через Brevo" }).fill(customer);
  await page.getByRole("button", { name: "Проверить Brevo" }).click();
  await expect(toast(page, `Тестовое письмо отправлено на ${customer}`)).toBeVisible();
  expect(await lettersVia(customer, "brevo")).toBe(1);
  await expect(page.getByText("Сегодня отправлено 2 из 300 писем")).toBeVisible();

  await brevoQuota("on");
  await resendQuota("on");
  await page.getByRole("button", { name: "Проверить Brevo" }).click();
  await page.getByRole("button", { name: "Проверить Resend" }).click();
  await expect(page.getByText("Лимит исчерпан", { exact: true })).toHaveCount(2);
  await expect(page.getByText(/Лимит Resend исчерпан.*уходят через Brevo/)).toBeVisible();
  await expect(page.getByText(/Лимит Brevo исчерпан.*уходят с почты магазина/)).toBeVisible();
  await page.screenshot({ path: info.outputPath("both-spent.png"), fullPage: true });
  await page.setViewportSize({ width: 360, height: 780 });
  expect(await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth)).toBeLessThanOrEqual(0);
  await page.screenshot({ path: info.outputPath("both-spent-360.png"), fullPage: true });
  await page.setViewportSize({ width: 1280, height: 800 });
  await resendQuota("off");
  await brevoQuota("off");

  await page.getByRole("button", { name: "Отключить Brevo" }).click();
  await dialog(page, "Отключить Brevo?").getByRole("button", { name: "Отключить" }).click();
  await expect(page.getByRole("button", { name: "Подключить Brevo" })).toBeVisible();
  await api.raw("delete", "/api/admin/mail/relays/RESEND");
  await api.raw("delete", "/api/admin/mail");
});
