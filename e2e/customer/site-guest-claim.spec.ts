/**
 * An order placed without signing in moves to the customer's account, all three ways in: the button on the order's page
 * (same browser), the orders list of the website and the orders list of the Mini App (a code to the e-mail).
 */
import { expect, test } from "./fixtures.js";
import { MINIAPP_URL, SITE_URL } from "../env.js";
import { createUser, newBuyerId } from "../lib/customer.js";
import { query } from "../lib/db.js";
import { installTelegramStub } from "../lib/tg-stub.js";
import { enterClaimCode, guestCheckout, payOnPage, placeGuestOrder, requestClaimCode } from "./guest-helpers.js";
import { siteLogin } from "./site-helpers.js";

test.use({ baseURL: SITE_URL });
test.beforeAll(() => guestCheckout(true));
test.afterAll(() => guestCheckout(false));

const mailbox = (project: string) => `claim-${project}-${newBuyerId()}@example.test`;

async function ownerOf(id: string): Promise<number | null> {
  const [row] = await query<{ user_id: number | null }>("SELECT user_id FROM orders WHERE id = UUID_TO_BIN(?)", [id]);
  return row.user_id === null ? null : Number(row.user_id);
}

test("сторінка замовлення: після оплати — вхід, підтвердження, далі замовлення в кабінеті", async ({ page, context, clientIp }, info) => {
  const id = await placeGuestOrder(page, mailbox(info.project.name));
  const toTelegram = page.getByRole("link", { name: "Додати в Telegram" });
  await expect(page.getByText("Очікує оплати").first()).toBeVisible();
  await expect(toTelegram).toHaveCount(0);

  // Back from the bank before it told the shop about the payment: the button appears by itself.
  await payOnPage(page, () => page.goto(`/o/${id}?payment=return`));
  await expect(toTelegram).toHaveAttribute("href", new RegExp(`/login\\?next=.*${id}`));
  await page.screenshot({ path: info.outputPath("to-telegram.png"), fullPage: true });

  const buyer = newBuyerId();
  await siteLogin(context, buyer, clientIp);
  await page.goto(`/o/${id}`);
  const confirm = page.getByRole("button", { name: "Додати до мого акаунта" });
  await expect(confirm).toBeVisible();
  // Signing in alone moves nothing.
  expect(await ownerOf(id)).toBeNull();
  await confirm.click();

  await expect(page).toHaveURL(new RegExp(`/account/orders/${id}`));
  await expect(page.getByText("E2E Кепка").first()).toBeVisible();
  await expect(page.getByText("249 ₴").first()).toBeVisible();
  expect(await ownerOf(id)).toBe(buyer);

  await page.goto(`/o/${id}`);
  await expect(page.getByRole("heading", { name: "Замовлення у вашому кабінеті" })).toBeVisible();
  await page.screenshot({ path: info.outputPath("linked.png"), fullPage: true });
});

test("кабінет сайту: код на пошту → замовлення додано", async ({ page, browser, clientIp }, info) => {
  const email = mailbox(info.project.name);
  const id = await placeGuestOrder(page, email);
  await payOnPage(page);

  const other = await browser.newContext({ baseURL: SITE_URL, locale: "uk-UA" });
  try {
    const buyer = newBuyerId();
    await siteLogin(other, buyer, clientIp);
    const account = await other.newPage();
    await account.goto("/account");
    await account.getByRole("button", { name: /Замовляли без входу/ }).click();
    await enterClaimCode(account, await requestClaimCode(account, email), id);
    await account.screenshot({ path: info.outputPath("choose.png"), fullPage: true });
    await account.getByRole("button", { name: "Додати до мого акаунта" }).click();
    await expect(account.locator(`a[href*="/account/orders/${id}"]`)).toBeVisible();
    expect(await ownerOf(id)).toBe(buyer);
  } finally {
    await other.close();
  }
});

test("Mini App: код на пошту переживає перезапуск → замовлення додано", async ({ page, browser }, info) => {
  const email = mailbox(info.project.name);
  const id = await placeGuestOrder(page, email);
  await payOnPage(page);

  const telegram = await browser.newContext({ baseURL: MINIAPP_URL, locale: "uk-UA" });
  try {
    const buyer = newBuyerId();
    await createUser(buyer);
    await installTelegramStub(telegram, buyer);
    const app = await telegram.newPage();
    await app.goto("/account");
    const open = app.getByRole("button", { name: /Замовляли без входу/ });
    await open.click();
    await app.screenshot({ path: info.outputPath("miniapp-email.png"), fullPage: true });
    const code = await requestClaimCode(app, email);

    // Reading the letter in the mail app closes the Mini App: the form comes back on the code step.
    await app.reload();
    await open.click();
    await enterClaimCode(app, code, id);
    await app.screenshot({ path: info.outputPath("miniapp-choose.png"), fullPage: true });
    await app.getByRole("button", { name: "Додати до мого акаунта" }).click();
    await expect(app.locator(`a[href*="/account/orders/${id}"]`)).toBeVisible();
    expect(await ownerOf(id)).toBe(buyer);
  } finally {
    await telegram.close();
  }
});
