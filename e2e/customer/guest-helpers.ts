/** Steps the specs about an order without signing in share. Text is Ukrainian: the specs run with locale uk-UA. */
import { expect, request, type Page } from "@playwright/test";
import { API_URL } from "../env.js";
import { login } from "../global-setup.js";
import { query } from "../lib/db.js";
import { letterTo } from "../lib/mailbox.js";
import { FakeMono } from "../lib/mono.js";
import { addToCartFromProduct, fillCheckoutContactsAndBranch } from "./site-helpers.js";

/** The switch is on only in these specs: the other ones pin the checkout that asks a visitor to sign in. */
export async function guestCheckout(on: boolean): Promise<void> {
  const ctx = await request.newContext({ baseURL: API_URL, extraHTTPHeaders: { Authorization: `Bearer ${await login()}` } });
  try {
    if (on) {
      const mail = await ctx.put("/api/admin/mail", { data: { address: "shop@example.test", password: "abcd efgh ijkl mnop" } });
      expect(mail.status(), await mail.text()).toBe(200);
    }
    const saved = await ctx.put("/api/admin/settings", { data: { values: { "checkout.guestEnabled": on } } });
    expect(saved.status(), await saved.text()).toBe(200);
  } finally {
    await ctx.dispose();
  }
}

/** The checkout asks first: sign in or go on without it. */
export async function openGuestForm(page: Page): Promise<void> {
  await page.goto("/checkout");
  await page.getByRole("link", { name: "Продовжити без входу" }).click();
  await expect(page).toHaveURL(/\/checkout\?guest=1$/);
}

/** Places an order with the 100 ₴ prepayment and stays on its page; returns the order id. */
export async function placeGuestOrder(page: Page, email: string): Promise<string> {
  // The seed has ten caps for the whole run: the one ordered here is added first, so the other specs keep theirs.
  await query("UPDATE products SET stock = stock + 1 WHERE slug = ?", ["e2e-kepka"]);
  await addToCartFromProduct(page, "e2e-kepka");
  await openGuestForm(page);
  await fillCheckoutContactsAndBranch(page);
  await page.getByRole("radio", { name: /Предоплата 100/ }).click();
  await page.getByRole("textbox", { name: "E-mail" }).fill(email);
  await page.getByRole("button", { name: "Оформити замовлення" }).click();
  const orderUrl = /\/o\/([0-9a-f-]{36})/;
  await expect(page).toHaveURL(orderUrl);
  return orderUrl.exec(page.url())![1];
}

/** «Оплатити» on the order page → (what the customer does meanwhile) → the fake bank says the invoice is paid. */
export async function payOnPage(page: Page, meanwhile?: () => Promise<unknown>): Promise<void> {
  await page.getByRole("button", { name: /^Оплатити/ }).first().click();
  const src = await page.getByRole("dialog").locator("iframe").getAttribute("src");
  await meanwhile?.();
  const mono = await FakeMono.create();
  try {
    expect(await mono.webhook(src!.split("/pay/")[1].split(/[?#]/)[0])).toBe(200);
  } finally {
    await mono.dispose();
  }
}

/** The open form «Додати замовлення»: asks for a code and takes it from the letter. */
export async function requestClaimCode(page: Page, email: string): Promise<string> {
  await page.getByRole("textbox", { name: "E-mail із замовлення" }).fill(email);
  await page.getByRole("button", { name: "Надіслати код", exact: true }).click();
  await expect(page.getByRole("textbox", { name: /Код із листа/ })).toBeVisible();
  const inLetter = /Ваш код:\s*(\d{6})/;
  return inLetter.exec(await letterTo(email, inLetter))![1];
}

/** A wrong code first, then the right one: the order is found and ticked. */
export async function enterClaimCode(page: Page, code: string, orderId: string): Promise<void> {
  const field = page.getByRole("textbox", { name: /Код із листа/ });
  const show = page.getByRole("button", { name: "Показати замовлення" });
  await field.fill(code === "000000" ? "111111" : "000000");
  await show.click();
  await expect(field).toHaveAttribute("aria-invalid", "true");
  await field.fill(code);
  await show.click();
  await expect(page.getByRole("checkbox", { name: new RegExp(orderId.slice(0, 8), "i") })).toBeChecked();
}
