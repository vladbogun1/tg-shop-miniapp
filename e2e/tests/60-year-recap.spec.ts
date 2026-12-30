/**
 * «Итоги года»: плашка и кнопка в «Метриках» есть только у того, кому загрузили страницу. Свою страницу общему
 * админу e2e не загружаем (плашка досталась бы соседним тестам, а удаления нет): его ответы подменяем.
 */
import type { Page } from "@playwright/test";
import { Api } from "../lib/api";
import { expect, test } from "../lib/test";

const ROOT = "/api/admin/year-recap/2026";
const HTML = `<!doctype html><html><head><title>t</title></head><body><button onclick="parent.postMessage('year-recap:close','*')">Готово</button></body></html>`;

async function recapReady(page: Page) {
  await page.route(`**${ROOT}`, (r) => r.fulfill({ json: { available: true } }));
  await page.route(`**${ROOT}/page`, (r) => r.fulfill({ json: { html: HTML } }));
}

test("страница другого админа загружается, но мне не видна", async ({ page }) => {
  const api = await Api.create();
  expect((await api.raw("put", `${ROOT}/pages/999999`, { html: HTML })).status).toBe(204);
  expect((await api.raw("get", ROOT)).body.available).toBe(false);
  expect((await api.raw("get", `${ROOT}/page`)).status).toBe(404);
  await api.dispose();

  const answered = page.waitForResponse((r) => r.url().endsWith(ROOT));
  await page.goto("/metrics");
  await answered;
  await expect(page.getByRole("heading", { name: "Метрики" })).toBeAttached();
  await expect(page.getByRole("button", { name: "Итоги года 2026" })).toBeHidden();
});

test("плашка пропадает после просмотра, кнопка в «Метриках» остаётся", async ({ page }) => {
  await recapReady(page);
  await page.goto("/");
  const banner = page.getByTestId("year-recap-banner");
  await banner.getByRole("button", { name: /Итоги 2026 года готовы/ }).click();
  const overlay = page.getByTestId("year-recap");
  await overlay.frameLocator("iframe").getByRole("button", { name: "Готово" }).click();
  await expect(overlay).toBeHidden();
  await expect(banner).toBeHidden();

  await page.goto("/metrics");
  await expect(banner).toBeHidden();
  await page.getByRole("button", { name: "Итоги года 2026" }).click();
  await expect(overlay.frameLocator("iframe").getByRole("button", { name: "Готово" })).toBeVisible();
  // Песочница: до хранилища и страницы админки у встроенной страницы доступа нет.
  await expect(overlay.locator("iframe")).toHaveAttribute("sandbox", "allow-scripts");
  await overlay.frameLocator("iframe").getByRole("button", { name: "Готово" }).click();
  await expect(overlay).toBeHidden();
});
