/**
 * Website, a customer without Telegram: orders with an e-mail and a prepayment, pays (fake monobank), gets the letters
 * (fake mail server) and opens the order from a letter in another browser with the last digits of the phone.
 */
import { expect, test } from "./fixtures.js";
import { SITE_URL } from "../env.js";
import { Api } from "../lib/api.js";
import { insertOrder, newBuyerId } from "../lib/customer.js";
import { query } from "../lib/db.js";
import { lettersWith, letterTo } from "../lib/mailbox.js";
import { FakeMono } from "../lib/mono.js";
import { guestCheckout, openGuestForm } from "./guest-helpers.js";
import { addToCartFromProduct, fillCheckoutContactsAndBranch } from "./site-helpers.js";

test.use({ baseURL: SITE_URL });

test.beforeAll(() => guestCheckout(true));
test.afterAll(() => guestCheckout(false));

test("номер проблемного покупця: без входу лише повна оплата, інший номер — як завжди", async ({ page }, info) => {
  const marked = newBuyerId();
  const national = `50${String(marked).slice(-7)}`;
  const { id } = await insertOrder({ buyer: marked, status: "DELIVERED" });
  await query("UPDATE orders SET phone = ? WHERE id = UUID_TO_BIN(?)", [`+380${national}`, id]);
  await query("INSERT INTO customer_flags (telegram_user_id, reason) VALUES (?, 'e2e')", [marked]);
  try {
    await addToCartFromProduct(page, "e2e-kepka");
    await openGuestForm(page);
    await fillCheckoutContactsAndBranch(page);
    const phone = page.getByRole("textbox", { name: "Телефон" });
    await phone.fill(`0${national}`);
    await page.getByRole("textbox", { name: "E-mail" }).fill(`marked-${marked}@example.test`);
    const prepay = page.getByRole("radio", { name: /Предоплата 100/ });
    await prepay.click();
    await page.getByRole("button", { name: "Оформити замовлення" }).click();

    await expect(page.getByText(/для цього номера доступна лише повна оплата онлайн/i)).toBeVisible();
    await expect(prepay).toHaveCount(0);
    await expect(page.getByRole("radio", { name: /Полная оплата онлайн/ })).toBeChecked();
    await expect(page.getByText(/Оплата 349 ₴ — на наступному кроці/)).toBeVisible();
    await page.screenshot({ path: info.outputPath("full-only.png"), fullPage: true });

    const switched = page.getByText(/Спосіб оплати змінено/);
    await expect(switched).toHaveCount(0);

    await phone.fill("0971234567");
    await expect(prepay).toBeVisible();
    await expect(switched).toHaveCount(0);
    await expect(page.getByText(/для цього номера доступна/i)).toHaveCount(0);
    await phone.fill(`0${national}`);
    await expect(prepay).toHaveCount(0);
    await page.getByRole("button", { name: "Оформити замовлення" }).click();
    await expect(page).toHaveURL(/\/o\/[0-9a-f-]{36}/);
  } finally {
    await query("DELETE FROM customer_flags WHERE telegram_user_id = ?", [marked]);
  }
});

test("без входу: e-mail → передоплата → лист із залишком → замовлення з листа в іншому браузері", async ({ page, browser }, info) => {
  test.setTimeout(180_000); // the letters of the chat wait for each other
  const email = `guest-${info.project.name}-${Date.now()}@example.test`;
  const shot = (name: string) => page.screenshot({ path: info.outputPath(`${name}.png`), fullPage: true });

  await addToCartFromProduct(page, "e2e-kepka");
  await test.step("спершу вибір: увійти або без входу; «Назад» повертає до нього", async () => {
    await page.goto("/checkout");
    await expect(page.getByRole("heading", { name: "Як оформимо замовлення?" })).toBeVisible();
    await expect(page.getByRole("textbox", { name: "E-mail" })).toHaveCount(0);
    await shot("choice");
    await page.getByRole("link", { name: "Увійти", exact: true }).last().click();
    await expect(page).toHaveURL(/\/login\?next=/);
    await page.goBack();
    await openGuestForm(page);
    await page.goBack();
    await expect(page.getByRole("heading", { name: "Як оформимо замовлення?" })).toBeVisible();
    await page.goForward();
  });

  await test.step("форма: e-mail обов'язковий, жодна оплата не вибрана наперед", async () => {
    await expect(page.getByRole("textbox", { name: "E-mail" })).toBeVisible();
    await expect(page.getByRole("textbox", { name: "Промокод" })).toHaveCount(0);
    await expect(page.getByRole("radio", { name: /Полная оплата онлайн/ })).not.toBeChecked();
    await expect(page.getByRole("radio", { name: /Предоплата 100/ })).not.toBeChecked();
    await fillCheckoutContactsAndBranch(page);
    await page.getByRole("radio", { name: /Предоплата 100/ }).click();
    await page.getByRole("button", { name: "Оформити замовлення" }).click();
    await expect(page.getByText("Вкажіть e-mail, наприклад name@gmail.com")).toBeVisible();
    await page.getByRole("textbox", { name: "E-mail" }).fill(email);
    await expect(page.getByText(/Оплата 100 ₴ — на наступному кроці, у вас буде 60 хв/)).toBeVisible();
    await shot("checkout");
    await page.getByRole("button", { name: "Оформити замовлення" }).click();
  });

  const orderUrl = /\/o\/([0-9a-f-]{36})/;
  await expect(page).toHaveURL(orderUrl);
  const id = orderUrl.exec(page.url())![1];
  await expect(page.getByText("Очікує оплати").first()).toBeVisible();
  await shot("order-new");

  const placed = await letterTo(email, "Зараз онлайн");
  expect(placed).toMatch(/Зараз онлайн: 100[^\n]*при отриманні на Новій пошті: 249/i);

  await test.step("передоплата", async () => {
    await page.getByRole("button", { name: /^Оплатити/ }).first().click();
    const src = await page.getByRole("dialog").locator("iframe").getAttribute("src");
    const mono = await FakeMono.create();
    try {
      expect(await mono.webhook(src!.split("/pay/")[1].split(/[?#]/)[0])).toBe(200);
    } finally {
      await mono.dispose();
    }
    const paid = await letterTo(email, "Оплату отримано");
    expect(paid).toContain("249");
    await page.goto(`/o/${id}`);
    await expect(page.getByText("249 ₴").first()).toBeVisible();
    await expect(page.getByRole("button", { name: /^Оплатити/ })).toHaveCount(0);
    // The chat of the order works by the guest's cookie, too.
    await expect(page.getByText(/Підключення/)).toHaveCount(0);
    await shot("order-prepaid");
  });

  await test.step("чат: кілька відповідей — один лист, прочитане на сторінці — без листа", async () => {
    const waiting = () =>
      query("SELECT id FROM mail_outbox WHERE ref_id = UUID_TO_BIN(?) AND kind = 'CHAT_REPLY' AND status = 'PENDING'", [id]);
    const shop = await Api.create();
    try {
      // The page is open, but the chat is far below the screen: that is not reading.
      await page.evaluate(() => window.scrollTo(0, 0));
      await expect(page.locator("#chat")).not.toBeInViewport({ ratio: 0.5 });
      await shop.answerInChat(id, "Перша відповідь");
      await shop.answerInChat(id, "Друга відповідь");
      const letter = await letterTo(email, "Перша відповідь");
      expect(letter).toContain("Друга відповідь");

      await page.locator("#chat").scrollIntoViewIfNeeded();
      await page.evaluate(() => document.getElementById("chat")!.scrollIntoView({ block: "center" }));
      await expect.poll(async () => (await shop.messages(id)).every((m) => m.senderType !== "ADMIN" || m.readAt)).toBe(true);
      await shop.answerInChat(id, "Третя відповідь");
      await expect(page.locator("#chat").getByText("Третя відповідь")).toBeVisible();
      await expect.poll(async () => (await waiting()).length).toBe(0);
      expect(await lettersWith(email, "Третя відповідь")).toBe(0);
    } finally {
      await shop.dispose();
    }
  });

  await test.step("посилання з листа в іншому браузері", async () => {
    const link = new RegExp(`${SITE_URL}/\\S*o/${id}#\\S+`).exec(placed)![0];
    const other = await browser.newContext({ locale: "uk-UA" });
    try {
      const guest = await other.newPage();
      await guest.goto(link);
      await guest.getByRole("textbox", { name: "Останні 4 цифри телефону" }).fill("4567");
      await guest.getByRole("button", { name: "Відкрити замовлення" }).click();
      await expect(guest.getByText("E2E Кепка").first()).toBeVisible();
      await expect(guest.getByText("249 ₴").first()).toBeVisible();
    } finally {
      await other.close();
    }
  });
});
