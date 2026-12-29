/**
 * «Поставки» from an order to the profit: the admin orders an out-of-stock mouse, a customer queues for it, the box is
 * counted and put on the shelf with a price confirmed by hand (the customer gets a hold), a bill is spread over the
 * goods, the customer buys from the hold, and the order and the supply both show the profit. The steps depend on each
 * other, so the spec runs in order.
 *
 * Customer calls go through a token signed with the e2e JWT secret (lib/api.ts CustomerApi).
 */
import fs from "node:fs";
import { CustomerApi } from "../lib/api";
import { query } from "../lib/db";
import { PREORDER, money } from "../lib/seed";
import { acceptBox, answerAll, choose, countBox, fillInPlace, picker, step, supplyIdOf, tab } from "../lib/supplies";
import { dialog, expect, openOrderFromBoard, test, toast } from "../lib/test";

test.describe.configure({ mode: "serial" });

const TITLE = "E2E Заказ у завода 38";
const PRICE_USD = 50;
const FX_RATE = 40; // 40 ₴ per $
const SALE_PRICE_MINOR = 349900;
const EXPENSE_USD = 10; // × 40 = 400 ₴ over 2 units = 200 ₴ each
const BOUGHT_MINOR = PRICE_USD * FX_RATE * 100;
const UNIT_COST_MINOR = BOUGHT_MINOR + (EXPENSE_USD * FX_RATE * 100) / 2; // 2 200 ₴

let supplyId = 0;
let orderId = "";

const stock = async (): Promise<number> => (await query<{ stock: number }>("SELECT stock FROM products WHERE id = UUID_TO_BIN(?)", [PREORDER.product]))[0].stock;

test("поставка из карточки товара: 2 шт, закупка, курс, доставка — заказ зафиксирован, склад прежний", async ({ page }) => {
  await page.goto(`/supplies/new?product=${PREORDER.product}`);
  await expect(page.getByRole("heading", { name: PREORDER.productTitle })).toBeVisible();
  const more = page.getByRole("button", { name: /^Больше: / });
  const qty = page.getByRole("list", { name: "Сколько штук" });
  while (!(await qty.getByText("2", { exact: true }).isVisible())) await more.click();
  await step(page, "Создать поставку").click();
  await page.waitForURL(/\/supplies\/\d+$/);
  supplyId = supplyIdOf(page);

  await fillInPlace(page, "Название поставки", TITLE);
  await expect(page.getByText(PREORDER.productTitle).first()).toBeVisible();
  await tab(page, /^Документы/).click();
  await choose(page, picker(page, "Валюта"), "$ доллар");
  await tab(page, /^Деньги/).click();
  await fillInPlace(page, "Курс USD", String(FX_RATE));
  const freight = page.locator("section").filter({ has: page.getByRole("heading", { name: "Международная доставка" }) });
  await choose(page, freight.locator('button[aria-haspopup="listbox"]'), "Бесплатная");
  await tab(page, /^Все/).click();
  await fillInPlace(page, "Цена закупки", String(PRICE_USD));

  // Nothing is printed on a supply typed by hand: the only question is about its total.
  expect(await answerAll(page)).toHaveLength(1);
  await step(page, "Зафиксировать заказ").click();
  await expect(toast(page, "Заказ зафиксирован")).toBeVisible();
  await expect(step(page, "Получить коробку")).toBeVisible();
  expect(await stock(), "заказ не меняет склад").toBe(0);
});

test("покупатель встал в очередь: «Что заказать», CSV и главная его видят", async ({ page }) => {
  const customer = await CustomerApi.create(PREORDER.customer.id);
  try {
    expect((await customer.subscribe(PREORDER.product, 1)).status).toBe("WAITING");
  } finally {
    await customer.dispose();
  }

  await page.goto("/supplies?view=demand");
  const row = page.getByRole("listitem").filter({ hasText: PREORDER.productTitle });
  await expect(row.getByText(/ждёт 1 чел\., 1\sшт\./)).toBeVisible();
  await expect(row.getByRole("link", { name: `Едет в поставке №${supplyId}` })).toBeVisible();

  // CSV of the queue (UTF-8 + BOM, «;»).
  const downloading = page.waitForEvent("download");
  await page.getByRole("button", { name: /CSV/ }).click();
  const csv = fs.readFileSync(await (await downloading).path(), "utf8");
  expect(csv).toContain("product;variant;name;username;qty;status");
  expect(csv).toContain(PREORDER.productTitle);
  expect(csv).toContain(PREORDER.customer.name);
  expect(csv).toContain(PREORDER.customer.username);

  await page.goto("/");
  await page.getByRole("button", { name: /Хотят купить/ }).click();
  await expect(page.getByRole("dialog", { name: "Хотят купить" }).getByText(PREORDER.productTitle).first()).toBeVisible();
});

test("коробка: пересчёт, своя цена, приход — остаток 2, бронь у ждущего", async ({ page, api }) => {
  await page.goto(`/supplies/${supplyId}`);
  await countBox(page, [2]);
  await expect(page.getByText("Бронь получит 1 человек")).toBeVisible();
  await expect(page.getByRole("button", { name: /^Зачислить/ }), "без цены не зачислить").toHaveCount(0);
  expect(await stock(), "расчёт не меняет склад").toBe(0);

  await page.getByRole("button", { name: "Своя", exact: true }).click();
  await page.getByRole("textbox", { name: /^Своя цена/ }).fill(String(SALE_PRICE_MINOR / 100));
  await page.getByRole("button", { name: "Подтвердить", exact: true }).click();
  await acceptBox(page);

  const product = await api.product(PREORDER.product);
  expect(product.stock).toBe(2);
  expect(product.priceMinor).toBe(SALE_PRICE_MINOR);
  const [mine] = await query<{ status: string; held: number }>("SELECT status, held_qty AS held FROM preorder_subscriptions WHERE user_id = ?", [PREORDER.customer.id]);
  expect(mine).toEqual({ status: "HELD", held: 1 });
});

test("расход поставки: сервер показывает новую закупку штуки, расходы закрываются", async ({ page }) => {
  await page.goto(`/supplies/${supplyId}?tab=money`);
  await expect(page.getByRole("heading", { name: "Расходы и счета" })).toBeVisible();
  await page.getByRole("button", { name: "Другой расход" }).click();
  const sheet = dialog(page, "Новый расход");
  await sheet.getByLabel("Сумма", { exact: true }).fill(String(EXPENSE_USD));
  await choose(page, picker(sheet, "Валюта"), "$ доллар");
  await sheet.getByLabel("Курс, ₴ за единицу").fill(String(FX_RATE));
  await expect(sheet.getByRole("button", { name: "Записать расход" }), "способ не выбран за человека").toBeDisabled();
  await sheet.getByRole("radio", { name: /По количеству/ }).check();
  await sheet.getByText("Закупка каждой штуки").click();
  await expect(sheet.getByText(money(UNIT_COST_MINOR)).first()).toBeVisible();
  await sheet.getByRole("button", { name: "Записать расход" }).click();
  await expect(toast(page, "Расход записан")).toBeVisible();
  await expect(sheet).toBeHidden();

  await page.getByRole("button", { name: "Все расходы учтены" }).click();
  await dialog(page, "Все расходы учтены?").getByRole("button", { name: "Да, все учтены" }).click();
  await expect(toast(page, "Расходы закрыты")).toBeVisible();
  await expect(page.getByText("Прибыль по этой поставке окончательная.")).toBeVisible();
});

test("покупка из брони: очередь BOUGHT, прибыль в заказе и во вкладке «Продажи»", async ({ page, api }) => {
  const customer = await CustomerApi.create(PREORDER.customer.id);
  try {
    ({ orderId } = await customer.placeOrder(PREORDER.customer.name, [{ productId: PREORDER.product, quantity: 1 }]));
  } finally {
    await customer.dispose();
  }

  const subs = await query<{ status: string; oid: string | null }>("SELECT status, HEX(order_id) AS oid FROM preorder_subscriptions WHERE user_id = ?", [PREORDER.customer.id]);
  expect(subs).toHaveLength(1);
  expect(subs[0].status).toBe("BOUGHT");
  expect(subs[0].oid?.toLowerCase()).toBe(orderId.replace(/-/g, ""));
  expect(await stock()).toBe(1);

  const drawer = await openOrderFromBoard(page, orderId, PREORDER.customer.name);
  // «Прибыль» is a fold: open it to see the cost.
  await drawer.getByRole("heading", { name: "Прибыль", level: 3 }).click();
  await expect(drawer.getByText("Себестоимость", { exact: true })).toBeVisible();
  await expect(drawer.getByText(money(UNIT_COST_MINOR)).first()).toBeVisible();
  const profit = (await api.raw("get", `/api/admin/costing/orders/${orderId}`)).body;
  expect(profit).toMatchObject({ revenueMinor: SALE_PRICE_MINOR, costMinor: UNIT_COST_MINOR, complete: true });

  await page.goto(`/supplies/${supplyId}?tab=sales`);
  const total = page.locator("section").filter({ has: page.getByRole("heading", { name: "Итог продаж" }) });
  await expect(total).toBeVisible();
  await expect(total.getByText("Получено", { exact: true })).toBeVisible();
  // An unpaid online order is not a sale yet, but the unit is spoken for.
  await expect(total.getByText("В заказах, ещё не оплачены")).toBeVisible();
  await expect(page.getByText("Ждём оплату")).toBeVisible();

  expect((await api.raw("patch", `/api/admin/orders/${orderId}/paid`, { receivedMinor: SALE_PRICE_MINOR })).status).toBe(200);
  await expect(async () => {
    await page.reload();
    await expect(total.getByText("Выручка")).toBeVisible();
    await expect(page.locator(`a[href="/orders/${orderId}"]`)).toBeVisible({ timeout: 2000 });
  }, "сводка продаж живёт в кэше до 15 секунд").toPass({ timeout: 30_000 });
  await expect(total.getByText(money(SALE_PRICE_MINOR - UNIT_COST_MINOR)).first()).toBeVisible();
});

test("«Метрики → Предзаказы», пустое «Что заказать» и готовая поставка в списке — без ошибок", async ({ page, api }) => {
  const failed: string[] = [];
  page.on("response", (r) => {
    if (r.url().includes("/api/") && r.status() >= 400) failed.push(`${r.status()} ${r.url()}`);
  });

  await page.goto("/metrics");
  await page.getByRole("button", { name: "Предзаказы", exact: true }).click();
  await expect(page).toHaveURL(/tab=preorders/);
  await expect(page.getByText("Подписок в очередь", { exact: true })).toBeVisible();
  await expect(page.getByText("Купили из брони", { exact: true })).toBeVisible();
  await expect(page.getByText("Не удалось загрузить")).toHaveCount(0);

  // Days are Kyiv days on the backend, so «today» is too (late in the evening the UTC date is still yesterday).
  const today = new Intl.DateTimeFormat("en-CA", { timeZone: "Europe/Kyiv" }).format(new Date());
  const { body } = await api.raw("get", `/api/admin/preorders/metrics?from=${today.slice(0, 8)}01&to=${today}`);
  expect((body as unknown as { subscriptions: number }).subscriptions).toBeGreaterThanOrEqual(1);

  // The only queue entry was bought: nobody waits any more.
  await page.goto("/supplies?view=demand");
  await expect(page.getByText("Сейчас никто не ждёт товар")).toBeVisible();
  await page.goto("/supplies");
  await expect(page.locator(`a[href="/supplies/${supplyId}"]`).first()).toContainText(TITLE);
  expect(failed).toEqual([]);
});

test("закладки старого раздела ведут на новые экраны", async ({ page }) => {
  for (const [from, to] of [
    ["/preorders", /\/supplies$/],
    ["/preorders?tab=drafts", /\/supplies\?.*task=WAITING/],
    ["/preorders?tab=demand", /\/supplies\?.*view=demand/],
    ["/opening-cost", /\/supplies\?.*view=opening/],
    [`/preorders?newProduct=${PREORDER.product}`, new RegExp(`/supplies/new\\?product=${PREORDER.product}`)],
    [`/preorders/${supplyId}`, new RegExp(`/supplies/${supplyId}$`)],
  ] as const) {
    await page.goto(from);
    await expect(page, from).toHaveURL(to);
  }
});
