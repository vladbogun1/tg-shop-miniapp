/**
 * Page helpers of «Поставки» shared by the specs of an order (38), of reading screenshots (45) and of the screenshot
 * tours (99-*): filling a field in place, answering the questions, counting a box and putting it on the shelf.
 */
import type { Locator, Page } from "@playwright/test";
import { FAKE_AI_URL } from "../env.js";
import type { Api } from "./api";
import { query } from "./db";
import { screenshotPng } from "./png";
import { dialog, expect } from "./test";

/** No S3 in the stack (an external database without MinIO): screenshots have nowhere to go. */
export const NO_S3 = process.env.E2E_EXTERNAL_DB === "1" && process.env.E2E_MINIO !== "1";

export async function fakeAi(pathname: "reset" | "mode", body: unknown = {}): Promise<void> {
  await fetch(`${FAKE_AI_URL}/__e2e/${pathname}`, { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify(body) });
}

export async function settings(api: Api, values: Record<string, unknown>): Promise<void> {
  expect((await api.raw("put", "/api/admin/settings", { values })).status).toBe(200);
}

/** Supplies whose goods were not received, their pictures and the AI tasks: the same picture must be readable again. */
export async function clearReading(): Promise<void> {
  // Received supplies stay: the receipts and lots of other specs hang on them.
  const mine = "SELECT s.id FROM (SELECT id FROM supplies WHERE id NOT IN (SELECT supply_id FROM supply_boxes)) s";
  for (const table of ["supply_events", "supply_lines", "supply_documents"]) await query(`DELETE FROM ${table} WHERE supply_id IN (${mine})`);
  await query(`DELETE FROM supplies WHERE id IN (${mine})`);
  await query("DELETE FROM ai_job_bodies WHERE job_id IN (SELECT id FROM ai_jobs WHERE feature IN ('SUPPLY_V4', 'SUPPLY_CARD'))");
  await query("DELETE FROM ai_jobs WHERE feature IN ('SUPPLY_V4', 'SUPPLY_CARD')");
  await query("DELETE FROM ai_files");
}

export const supplyIdOf = (page: Page) => Number(new URL(page.url()).pathname.split("/").pop());

/** The big button at the bottom: the next step of the supply. */
export const step = (page: Page, name: string | RegExp) => page.getByRole("button", { name }).last();

export const tab = (page: Page, name: string | RegExp) => page.getByRole("tab", { name });

/** A value edited where it is read: press, type, leave. */
export async function fillInPlace(scope: Page | Locator, label: string, value: string): Promise<void> {
  await scope.getByRole("button", { name: new RegExp(`^${label}: .*Изменить$`) }).first().click();
  const field = scope.getByRole("textbox", { name: label, exact: true });
  await field.fill(value);
  await field.press("Enter");
  await expect(field).toHaveCount(0);
}

/** The own drop-down of the admin (components/ui/Select): a button whose caption is only a neighbour. */
export const picker = (scope: Page | Locator, label: string) => scope.locator(`.field-label:text-is("${label}") + button`);

export async function choose(page: Page, button: Locator, option: string): Promise<void> {
  await button.click();
  await page.locator(".elevated").getByRole("button", { name: option, exact: true }).click();
}

/** Uploads one screenshot and starts the reading; the page is already the new supply. */
export async function readScreenshot(page: Page): Promise<number> {
  await page.goto("/supplies/new");
  await page.locator('input[type="file"]').first().setInputFiles({ name: "order.png", mimeType: "image/png", buffer: screenshotPng() });
  await step(page, /^Прочитать 1/).click({ timeout: 30_000 });
  await page.waitForURL(/\/supplies\/\d+$/);
  return supplyIdOf(page);
}

/** The reading is over when the bottom button offers something to do. */
export async function readingDone(page: Page): Promise<void> {
  await expect(tab(page, /^Все/)).toBeVisible();
  await expect(page.getByText(/^Читаем скрины · готово/)).toHaveCount(0, { timeout: 60_000 });
  await expect(page.getByRole("button", { name: "Читаем скрины" })).toHaveCount(0, { timeout: 60_000 });
}

/**
 * Answers every question the way a person with the parcel would: the same product if one matches fully, a new one
 * otherwise, the first offered number. Returns the headings of the questions, in order.
 */
export async function answerAll(page: Page): Promise<string[]> {
  await step(page, /^Разобрать \d+ вопр/).click();
  const sheet = dialog(page);
  const asked: string[] = [];
  const over = sheet.getByRole("button", { name: "Вернуться к сверке" });
  const absent = sheet.getByRole("button", { name: "Товара нет в магазине" });
  const choices = sheet.locator(".grid button");
  const field = sheet.locator("form input");
  const quick = { timeout: 2000 };
  const answerOne = async () => {
    if (await absent.isVisible()) {
      const same = sheet.locator("li button", { hasText: "Всё совпадает" });
      if ((await same.count()) > 0) await same.first().click(quick);
      else await absent.click(quick);
    } else if ((await choices.count()) > 0) await choices.first().click(quick);
    else {
      await field.fill("1", quick);
      await sheet.getByRole("button", { name: "Готово" }).click(quick);
    }
  };
  for (let i = 0; i < 20; i++) {
    await expect(over.or(absent).or(choices.first()).or(field).first()).toBeVisible();
    if (await over.isVisible()) break;
    const title = await sheet.locator("h2").last().innerText({ timeout: 2000 }).catch(() => "");
    // The card of the previous question may still be leaving the screen: then look again.
    const answered = await answerOne().then(() => true, () => false);
    if (!answered) continue;
    asked.push(title);
    const accepted = sheet.getByRole("status").filter({ hasText: "Ответ принят" });
    await accepted.waitFor({ state: "attached", timeout: 3000 }).catch(() => undefined);
    await expect(accepted).toHaveCount(0, { timeout: 20_000 });
  }
  await over.click();
  return asked;
}

/** «Совпадает со скрином» on every line that was read and not looked at yet. */
export async function lookAll(page: Page, lines: number): Promise<void> {
  await step(page, /^Сверить \d+ позиц/).click();
  const ok = page.getByRole("button", { name: "Совпадает со скрином" });
  for (let left = lines; left > 0; left--) {
    await expect(ok).toHaveCount(left);
    await ok.first().click();
  }
  await expect(ok).toHaveCount(0);
}

/** Counts the goods of the next box in the order of the list and opens «что изменится в магазине». */
export async function countBox(page: Page, units: number[]): Promise<void> {
  await step(page, /^(Получить коробку|Продолжить пересчёт)$/).click();
  await expect(page.getByRole("heading", { name: "Пересчитайте товары" })).toBeVisible();
  const rows = page.locator('li[id^="count-"]');
  await expect(rows).toHaveCount(units.length);
  for (const [i, n] of units.entries()) await rows.nth(i).getByRole("button", { name: String(n), exact: true }).click();
  await step(page, "Сравнить с заказом").click();
  await expect(page.getByText("Проверьте цену каждого товара")).toBeVisible();
}

/** Puts the counted box on the shelf and waits until the full-screen scene is gone. */
export async function acceptBox(page: Page): Promise<void> {
  await step(page, /^Зачислить/).click();
  await expect(page.getByRole("heading", { name: "Принято" })).toBeVisible();
  await expect(page.getByRole("dialog", { name: "Приход коробки" })).toHaveCount(0);
}
