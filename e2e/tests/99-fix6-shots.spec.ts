/**
 * Снимки «Поставок» для проверки вёрстки глазами (`FIX6_SHOTS=1`, иначе пропускается — в CI не идёт): загрузка скринов,
 * сверка с открытыми вопросами, карточка вопроса, деньги, документы, сбой чтения, список и «Что заказать». На 7 ширинах
 * (320…1440), в `_shots/fix6-*.png`, находки вёрстки — в `qa-layout.jsonl`.
 */
import path from "node:path";
import type { Page } from "@playwright/test";
import { REPO_ROOT } from "../env.js";
import { checkLayout, heightFor, shotWidths } from "../lib/layout-qa";
import { screenshotPng } from "../lib/png";
import { clearReading, fakeAi, readScreenshot, readingDone, settings, step } from "../lib/supplies";
import { expect, test } from "../lib/test";

const SHOTS = path.join(REPO_ROOT, "_shots");
const WIDTHS = shotWidths([320, 360, 390, 768, 1024, 1280, 1440]);

test.skip(!process.env.FIX6_SHOTS, "только по FIX6_SHOTS=1");
test.describe.configure({ mode: "serial" });
test.setTimeout(300_000);

test.beforeEach(async ({ api }) => {
  await clearReading();
  await fakeAi("reset");
  await settings(api, { "ai.feature.supply": true, "ai.dayLimitCents": null });
});

test.afterAll(clearReading);

async function widths(page: Page, name: string) {
  const scroll: string[] = [];
  for (const w of WIDTHS) {
    await page.setViewportSize({ width: w, height: heightFor(w) });
    await page.waitForTimeout(400);
    const issues = await checkLayout(page, `fix6-${name}-${w}`);
    if (issues.some((i) => i.kind === "page-scroll")) scroll.push(`${name} @${w}`);
    await page.screenshot({ path: path.join(SHOTS, `fix6-${name}-${w}.png`) });
  }
  expect(scroll, "страница едет вбок").toEqual([]);
}

test("скрины выбраны: процент загрузки и готовность", async ({ page }) => {
  await page.route("**/api/admin/ai/files", async (route) => {
    if (route.request().method() !== "POST") return route.continue();
    await new Promise((r) => setTimeout(r, 1500));
    await route.continue();
  });
  await page.goto("/supplies/new");
  await page.locator('input[type="file"]').first().setInputFiles(["1.png", "2.png"].map((name) => ({ name, mimeType: "image/png", buffer: screenshotPng() })));
  await expect(step(page, "Загружаем скрины")).toBeVisible();
  await page.screenshot({ path: path.join(SHOTS, "fix6-uploading.png") });
  await expect(step(page, /^Прочитать \d/)).toBeEnabled({ timeout: 30_000 });
  await widths(page, "uploaded");
});

test("сверка: таблица, вопрос, деньги, документы, список", async ({ page }) => {
  await fakeAi("mode", { doubt: true });
  const id = await readScreenshot(page);
  await readingDone(page);
  await widths(page, "review");
  // Главная кнопка на самом узком телефоне видна без прокрутки.
  await page.setViewportSize({ width: 320, height: 812 });
  await expect(step(page, /^Разобрать/)).toBeInViewport();
  await step(page, /^Разобрать/).click();
  await widths(page, "question");
  for (const [name, at] of [["money", `/supplies/${id}?tab=money`], ["docs", `/supplies/${id}?tab=docs`], ["list", "/supplies"], ["demand", "/supplies?view=demand"], ["opening", "/supplies?view=opening"]] as const) {
    await page.goto(at);
    await page.waitForLoadState("networkidle").catch(() => undefined);
    await widths(page, name);
  }
});

test("чтение не удалось", async ({ page }) => {
  await fakeAi("mode", { mode: "bad" });
  await readScreenshot(page);
  await expect(page.getByRole("button", { name: "Перечитать", exact: true })).toBeVisible({ timeout: 90_000 });
  await widths(page, "failed");
});
