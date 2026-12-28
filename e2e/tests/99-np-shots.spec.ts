/**
 * Снимки экранов Новой Почты для проверки вёрстки глазами (`NP_SHOTS=1`, иначе пропускается — в CI не идёт):
 * настройки НП (отправитель с отделениями, коробки, вебхуки, размеры), «Отправка» с ТТН и пакетной панелью,
 * вес и коробка в товаре. Ответы `/api/admin/np/*` подменены (`page.route`) выдуманными данными —
 * ни ключ НП, ни боевые ТТН не участвуют. Ширины 375 и 1440, файлы — `_shots/np-*.png`.
 */
import path from "node:path";
import type { Page, Route } from "@playwright/test";
import { REPO_ROOT } from "../env.js";
import { PRODUCT } from "../lib/seed";
import { dialog, expect, test } from "../lib/test";

const SHOTS = path.join(REPO_ROOT, "_shots");
const WIDTHS = process.env.NP_WIDTHS?.split(",").map(Number) ?? [375, 1440];

test.skip(!process.env.NP_SHOTS, "только по NP_SHOTS=1");
test.describe.configure({ mode: "serial" });
test.setTimeout(180_000);

const json = (route: Route, body: unknown) => route.fulfill({ status: 200, contentType: "application/json", body: JSON.stringify(body) });

const BRANCHES = [
  { ref: "wh-1", number: "1", description: "Відділення №1: вул. Тестова, 1", cityRef: "c-1", cityName: "Київ" },
  { ref: "wh-2", number: "25", description: "Відділення №25: просп. Прикладний, 10", cityRef: "c-1", cityName: "Київ" },
];

const SENDER = {
  keyConfigured: true,
  dryRun: true,
  sender: {
    counterpartyRef: "cp-1",
    counterpartyName: "ФОП Тестовий Т. Т.",
    ownershipForm: "PrivatePerson",
    contactRef: "ct-1",
    contactName: "Тестовий Тест",
    phone: "380000000000",
    contacts: [{ ref: "ct-1", name: "Тестовий Тест", phone: "380000000000" }],
    warehouses: BRANCHES,
    defaultWarehouseRef: "wh-2",
    loadedAt: "2026-11-11T09:00:00Z",
  },
};

const account = (over: Record<string, unknown>) => ({
  id: "a-1", name: "Основной", keyState: "SET", keyTail: "1111", serverKey: true, creating: false, closed: false,
  sender: SENDER.sender, inWork: 0, deletable: false, notReady: null, ...over,
});
const ONE = [account({ creating: true, inWork: 43, deletable: false })];
const MANY = [
  account({ inWork: 43 }),
  account({ id: "a-2", name: "Второй кабинет с длинным названием для проверки", keyTail: "2222", serverKey: false, creating: true, inWork: 3 }),
  account({ id: "a-3", name: "Новый", keyTail: "3333", serverKey: false, deletable: true, notReady: "не выбраны отделения отправки", sender: { ...SENDER.sender, warehouses: [], defaultWarehouseRef: null } }),
  account({ id: "a-4", name: "Прошлогодний", keyState: "MISSING", keyTail: null, serverKey: false, closed: true, notReady: "он закрыт" }),
];

const box = (id: string, name: string, l: number, w: number, heights: number[], inStock: boolean, kind = "BOX") => ({
  id,
  code: null,
  name,
  kind,
  lengthMm: l,
  widthMm: w,
  heightsMm: heights,
  tareG: 100,
  packMinor: 1500,
  packEstimated: true,
  inStock,
  own: false,
  sortOrder: 0,
  options: heights.map((h, i) => ({ heightMm: h, label: i === 0 ? name : `${name} · ${h / 10} см`, full: i === 0 })),
});
const BOXES = [
  box("b-1", "Мала", 200, 150, [100], true),
  box("b-5", "Коробка 5 кг", 400, 240, [200, 130, 80], true),
  box("b-10", "Коробка 10 кг", 400, 340, [285, 200, 140, 85], false),
  box("b-bag", "Пакет фирменный 1 кг", 360, 250, [], true, "BAG"),
];
const PACKING = {
  boxSuggested: "Коробка 5 кг · 13 см",
  boxSuggestedSource: "по прошлым заказам ×3",
  boxLabel: null,
  boxId: null,
  boxHeightMm: null,
  boxConfirmedAt: null,
  boxConfirmedBy: null,
  printed: true,
  unconfirmed: true,
  statusCode: "1",
  npWeightG: null,
  npVolumeWeightG: null,
  npFactualWeightG: null,
  npCostMinor: null,
  npMeasuredAt: null,
};

const SIZE = { weightG: 450, lengthMm: 200, widthMm: 150, heightMm: 60 };
const EMPTY = { weightG: null, lengthMm: null, widthMm: null, heightMm: null };

async function mockNp(page: Page, accounts: unknown[] = ONE) {
  await page.route("**/api/admin/np/sender", (r) => json(r, SENDER));
  await page.route("**/api/admin/np/accounts", (r) => json(r, { accounts, dryRun: false }));
  await page.route("**/api/admin/np/boxes", (r) => json(r, { reviewed: true, boxes: BOXES }));
  await page.route("**/api/admin/np/accounts/*/webhook", (r) =>
    json(r, { configured: true, url: "https://example.test/api/np/webhook", subscriptions: [{ id: "sub-1", type: "status", url: "https://example.test/api/np/webhook", active: true }], error: null })
  );
  await page.route("**/api/admin/np/size/categories", (r) =>
    json(r, [
      { id: "cat-1", parentId: null, name: "Мишки", size: SIZE },
      { id: "cat-2", parentId: "cat-1", name: "Бездротові", size: EMPTY },
      { id: "cat-3", parentId: null, name: "Килимки", size: { weightG: 600, lengthMm: 450, widthMm: 100, heightMm: 100 } },
    ])
  );
  await page.route("**/api/admin/np/size/products/*", (r) =>
    json(r, { id: PRODUCT.socks, size: SIZE, variants: [{ id: "v-1", name: "Чорний", size: EMPTY }], categoryId: null })
  );
}

const STAGES = [
  { shipmentStage: null, shipmentOrigin: null, shipmentStaleReasons: [], trackingNumber: null },
  { shipmentStage: "CREATED", shipmentOrigin: "API", shipmentStaleReasons: [], trackingNumber: "20450000000001", shipmentStatusText: "Створено", shipmentPacking: PACKING },
  { shipmentStage: "CREATED", shipmentOrigin: "API", shipmentStaleReasons: ["Получатель или адрес доставки изменились"], trackingNumber: "20450000000002", shipmentStatusText: "Створено" },
];

async function mockDispatch(page: Page) {
  await page.route("**/api/admin/orders/dispatch*", async (route) => {
    if (route.request().method() !== "GET") return route.continue();
    const res = await route.fetch();
    const orders = (await res.json()) as Record<string, unknown>[];
    const np = orders.map((o, i) =>
      i < STAGES.length
        ? { ...o, deliveryMethod: "NOVA_POSHTA", npServiceType: i === 1 ? "POSTOMAT" : i === 2 ? "DOORS" : "WAREHOUSE", ...(i === 2 && { npStreetName: "вул. Хрещатик", npBuilding: "22", npFlat: "14" }), paymentOnDelivery: i === 0, ...STAGES[i] }
        : o
    );
    await json(route, np);
  });
}

async function shoot(page: Page, name: string, width: number) {
  await page.setViewportSize({ width, height: width < 768 ? 812 : 900 });
  await page.waitForTimeout(400);
  await page.screenshot({ path: path.join(SHOTS, `np-${name}-${width}.png`), fullPage: true });
}

for (const width of WIDTHS) {
  test(`настройки НП — ${width}`, async ({ page }) => {
    await mockNp(page);
    await page.setViewportSize({ width, height: 900 });
    // «Настройки → Доставка»: отправитель (с коробками) — на вкладке «ТТН и отправитель», размеры по категориям — на «Коробки и вес».
    await page.goto("/settings/delivery?tab=ttn");
    const ttn = page.locator("#group-novaposhta-ttn");
    await expect(ttn.getByRole("heading", { name: "Кабинеты Новой Почты" })).toBeVisible();
    await expect(ttn.getByText("Мала", { exact: true })).toBeVisible();
    await ttn.scrollIntoViewIfNeeded();
    await page.setViewportSize({ width, height: width < 768 ? 812 : 900 });
    await ttn.screenshot({ path: path.join(SHOTS, `np-settings-ttn-${width}.png`) });

    await page.getByRole("tab", { name: /^Коробки и вес/ }).click();
    const boxes = page.locator("#group-novaposhta-boxes");
    await expect(boxes.getByRole("heading", { name: "Размеры по категориям" })).toBeVisible();
    await boxes.scrollIntoViewIfNeeded();
    await boxes.screenshot({ path: path.join(SHOTS, `np-settings-boxes-${width}.png`) });
  });

  test(`несколько кабинетов — ${width}`, async ({ page }) => {
    await mockNp(page, MANY);
    await page.setViewportSize({ width, height: width < 768 ? 812 : 900 });
    await page.goto("/settings/delivery?tab=ttn");
    const list = page.getByRole("list", { name: "Кабинеты Новой Почты" });
    await expect(list.getByRole("heading", { name: "Прошлогодний" })).toBeVisible();
    const overflow = await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
    expect(overflow).toBeLessThanOrEqual(0);
    await list.screenshot({ path: path.join(SHOTS, `np-accounts-${width}.png`) });

    await list.getByRole("button", { name: "Создавать ТТН здесь" }).first().click();
    await expect(page.getByText("Создавать новые ТТН через «Основной»?")).toBeVisible();
    await shoot(page, "accounts-switch", width);
    await page.keyboard.press("Escape");
    await list.getByRole("button", { name: "Действия: Новый" }).click();
    await expect(page.getByText("Удалить кабинет")).toBeVisible();
    await shoot(page, "accounts-menu", width);
    await page.keyboard.press("Escape");
    await page.getByRole("button", { name: "Добавить кабинет" }).click();
    await expect(dialog(page, "Новый кабинет")).toBeVisible();
    await shoot(page, "accounts-add", width);

    await page.goto("/settings/delivery?tab=tracking");
    await page.waitForTimeout(500);
    await shoot(page, "accounts-webhook", width);
  });

  test(`отправка с ТТН — ${width}`, async ({ page }) => {
    await mockNp(page);
    await mockDispatch(page);
    await page.setViewportSize({ width, height: 900 });
    await page.goto("/dispatch");
    await expect(page.getByText("ТТН устарела").first()).toBeVisible();
    await shoot(page, "dispatch", width);
  });

  test(`вес и коробка в товаре — ${width}`, async ({ page }) => {
    await mockNp(page);
    await page.setViewportSize({ width, height: 900 });
    await page.goto(`/products?edit=${PRODUCT.socks}`);
    const modal = dialog(page, "Редактировать товар");
    await modal.getByRole("button", { name: "Шаг 3: Цена и склад" }).click();
    const saveSize = modal.getByRole("button", { name: "Сохранить размеры" });
    await expect(saveSize).toBeVisible();
    // Блок внизу шага, внутри прокрутки окна: снимаем видимую часть окна, а не всю страницу.
    await page.setViewportSize({ width, height: width < 768 ? 812 : 900 });
    await saveSize.scrollIntoViewIfNeeded();
    await page.waitForTimeout(300);
    await page.screenshot({ path: path.join(SHOTS, `np-product-size-${width}.png`) });
  });
}
