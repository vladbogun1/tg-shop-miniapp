/**
 * Снимки второй доводки ИИ для проверки вёрстки глазами (`FIX2_SHOTS=1`, иначе пропускается — в CI не идёт):
 * блок «ИИ» в настройках — на 320, 375 и 1440 px (загрузку скринов поставки снимает `99-fix6-shots`), в
 * `_shots/fix2-*.png` корня репозитория. Ручной пакет снимает `99-fix3-shots` (он теперь задача на сервере).
 */
import fs from "node:fs";
import path from "node:path";
import type { Page } from "@playwright/test";
import { REPO_ROOT } from "../env.js";
import { checkLayout, heightFor, shotWidths } from "../lib/layout-qa";
import type { Api } from "../lib/api";
import { withDb } from "../lib/db";
import { expect, test } from "../lib/test";

const SHOTS = path.join(REPO_ROOT, "_shots");
const WIDTHS = shotWidths([1440, 375, 320]);

test.skip(!process.env.FIX2_SHOTS, "только по FIX2_SHOTS=1");
test.describe.configure({ mode: "serial" });
test.setTimeout(240_000);

const size = (page: Page, w: number) => page.setViewportSize({ width: w, height: heightFor(w) });
const shot = async (page: Page, name: string) => {
  await checkLayout(page, `fix2-${name}`);
  await page.screenshot({ path: path.join(SHOTS, `fix2-${name}.png`) });
};

async function setting(api: Api, values: Record<string, unknown>) {
  expect((await api.raw("put", "/api/admin/settings", { values })).status).toBe(200);
}

test.beforeAll(() => {
  fs.mkdirSync(SHOTS, { recursive: true });
});

test.afterAll(async ({ api }) => {
  await setting(api, { "ai.enabled": null, "ai.feature.supply": null });
  await withDb((conn) => conn.query("DELETE FROM ai_files"));
});

test("настройки «ИИ»: блоки, лимиты в долларах, «Дополнительно» и история", async ({ page, api }) => {
  await setting(api, { "ai.monthLimitCents": 1250 });
  await setting(api, { "ai.monthLimitCents": null });
  const group = page.locator("#group-ai");
  for (const w of WIDTHS) {
    await size(page, w);
    await page.goto("/settings/ai");
    await expect(group.getByRole("heading", { name: "Лимиты" })).toBeVisible();
    await group.getByRole("heading", { name: "Состояние" }).scrollIntoViewIfNeeded();
    await page.waitForTimeout(250);
    await shot(page, `settings-top-${w}`);
    await group.getByRole("heading", { name: "Функции" }).scrollIntoViewIfNeeded();
    await shot(page, `settings-functions-${w}`);
    // Раскрываем то, что ещё закрыто (после перехода на другой ширине раскрывашки могут быть закрыты).
    for (const name of [/Дополнительно/, /История изменений/]) {
      const b = group.getByRole("button", { name });
      if ((await b.getAttribute("aria-expanded")) !== "true") await b.click();
    }
    await expect(group.getByLabel("История изменений настроек ИИ")).toBeVisible();
    await group.getByRole("button", { name: /История изменений/ }).scrollIntoViewIfNeeded();
    await page.waitForTimeout(250);
    await shot(page, `settings-more-${w}`);
  }
});
