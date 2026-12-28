/** Снимки экрана «ФОПы» и его окон на разных ширинах (`NP_SHOTS=1`, в CI не идёт). Данные подменены. Файлы — `_shots/sellers-*.png`. */
import path from "node:path";
import type { Page, Route } from "@playwright/test";
import { REPO_ROOT } from "../env.js";
import { checkLayout, heightFor, shotWidths } from "../lib/layout-qa";
import { ORDER } from "../lib/seed";
import { dialog, expect, orderDrawer, test } from "../lib/test";

const SHOTS = path.join(REPO_ROOT, "_shots");
test.skip(!process.env.NP_SHOTS, "только по NP_SHOTS=1");
test.setTimeout(120_000);

const json = (route: Route, body: unknown) => route.fulfill({ status: 200, contentType: "application/json", body: JSON.stringify(body) });
const seller = (over: object) => ({
  id: "s-1", name: "Первый", main: true, share: 1, receivedMinor: 695_159_800, expectedMinor: 4_215_050, limitMinor: 721_159_800,
  otherIncomeMinor: 12_000_000, leftMinor: 9_784_950, toShip: 0, notReady: null, ...over,
});
const SELLERS = [
  seller({}),
  seller({ id: "s-2", name: "Второй ФОП с очень длинным названием для проверки", main: false, receivedMinor: 98_765_400, otherIncomeMinor: 0, leftMinor: 618_179_350, toShip: 23 }),
  seller({ id: "s-3", name: "Третий", main: false, share: 0, receivedMinor: 730_000_000, expectedMinor: 0, otherIncomeMinor: 0, leftMinor: -8_840_200, notReady: "нет рабочего ключа API, касса monobank: своей нет" }),
  seller({ id: "s-4", name: "Без лимита", main: false, share: 0, receivedMinor: 0, expectedMinor: 0, otherIncomeMinor: 0, limitMinor: null, leftMinor: null }),
];
const cashier = (over: object) => ({ sellerId: "s-1", sellerName: "Первый", own: true, server: true, first: true, working: true, keyTail: "a1b2", merchantName: "Магазин", taxCodes: "", ...over });
const CASHIERS = [
  cashier({}),
  cashier({ sellerId: "s-2", sellerName: SELLERS[1].name, server: false, first: false, keyTail: "9zzz", merchantName: "Мерчант с довольно длинным названием" }),
  cashier({ sellerId: "s-3", sellerName: "Третий", server: false, first: false, working: false, keyTail: null }),
  cashier({ sellerId: "s-4", sellerName: "Без лимита", own: false, server: false, first: false, working: false, keyTail: null, merchantName: null }),
];

async function mock(page: Page) {
  await page.route("**/api/admin/sellers", (r) => json(r, { rule: "TURNOVER", reserveMinor: 5_000_000, year: 2026, turnoverBlocked: null, sellers: SELLERS }));
  await page.route("**/api/admin/cashiers", (r) => json(r, CASHIERS));
}

for (const width of shotWidths([320, 375, 768, 1024, 1440])) {
  test(`ФОПы — ${width}`, async ({ page }) => {
    await mock(page);
    await page.setViewportSize({ width, height: heightFor(width) });
    await page.goto("/settings/sellers");
    await expect(page.getByRole("heading", { name: "Третий" })).toBeVisible();
    const issues = await checkLayout(page, `sellers-${width}`);
    await page.screenshot({ path: path.join(SHOTS, `sellers-${width}.png`), fullPage: true });

    const second = page.getByRole("listitem").filter({ has: page.getByRole("heading", { name: SELLERS[1].name }) });
    for (const [name, open] of [
      ["plan", () => second.getByRole("button", { name: "Лимит и доля" }).click()],
      ["move", () => second.getByRole("button", { name: /^Передать/ }).click()],
    ] as const) {
      await open();
      await expect(dialog(page)).toBeVisible();
      await page.waitForTimeout(400);
      issues.push(...(await checkLayout(page, `sellers-${name}-${width}`)));
      await page.screenshot({ path: path.join(SHOTS, `sellers-${name}-${width}.png`) });
      await page.keyboard.press("Escape");
      await expect(dialog(page)).toHaveCount(0);
    }
    await second.getByRole("button", { name: /^Касса:/ }).click();
    await page.getByRole("menuitem", { name: "Заменить токен" }).or(page.getByRole("dialog").getByRole("button", { name: "Заменить токен" })).click();
    await expect(page.getByLabel("Токен эквайринга monobank")).toBeVisible();
    await page.waitForTimeout(400);
    await page.screenshot({ path: path.join(SHOTS, `sellers-token-${width}.png`) });
    // Счётчик на колокольчике шапки свисает нарочно — это не этот экран.
    expect(issues.filter((i) => i.what !== "a «9»")).toEqual([]);
  });

  test(`ФОП в карточке заказа — ${width}`, async ({ page }) => {
    await page.route("**/api/admin/sellers/options", (r) => json(r, SELLERS.map(({ id, name, main }) => ({ id, name, main }))));
    await page.setViewportSize({ width, height: heightFor(width) });
    await page.goto(`/orders/${ORDER.approved}`);
    const row = orderDrawer(page, ORDER.approved).getByText(/^ФОП: /);
    await expect(row).toBeVisible();
    await page.waitForLoadState("networkidle");
    await row.evaluate((el) => el.scrollIntoView({ block: "center" }));
    await page.waitForTimeout(400);
    await page.screenshot({ path: path.join(SHOTS, `sellers-order-${width}.png`) });
  });
}
