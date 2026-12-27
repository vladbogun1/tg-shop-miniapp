/**
 * «Что нового»: заметка о релизе → плашка в админке → страница → прочитано. Заметку публикует обычный вызов API,
 * как это делает релизный скрипт.
 */
import fs from "node:fs";
import path from "node:path";
import { Api } from "../lib/api";
import { E2E_DIR } from "../env.js";
import { expect, test } from "../lib/test";

const NOTE = JSON.parse(fs.readFileSync(path.join(E2E_DIR, "fixtures", "release-note.json"), "utf8")) as { title: string };
const ROOT = "/api/admin/whats-new";

let api: Api;
test.beforeAll(async () => {
  api = await Api.create();
});
/** Плашка не должна достаться соседним тестам. */
test.afterAll(async () => {
  const { body } = await api.raw("get", ROOT);
  await api.raw("post", `${ROOT}/seen`, { lastId: body.lastId });
  await api.dispose();
});

/** `minor.<номер попытки>`: повтор той же версии — исправление, плашку он не показывает. */
async function publish(minor: string, title: string) {
  const version = `${minor}.${test.info().retry}`;
  expect((await api.raw("put", `${ROOT}/${version}`, { ...NOTE, title })).status).toBe(204);
}

test("плашка ведёт на страницу, после чтения её нет, пометка «Новое» держится до ухода", async ({ page }) => {
  await publish("v3.83", NOTE.title);
  await page.goto("/");
  const banner = page.getByTestId("release-banner");
  await expect(banner).toContainText(NOTE.title);

  await banner.getByRole("link").click();
  await expect(page).toHaveURL(/\/whats-new$/);
  await expect(banner).toBeHidden();
  const note = page.getByTestId("release-note").first();
  await expect(note).toContainText("v3.83.");
  await expect(note.getByText("Новое", { exact: true }).first()).toBeVisible();
  await expect(note.getByRole("region", { name: "Обратите внимание" })).toBeVisible();
  await expect(note.getByText("Mini App").first()).toBeVisible();

  await expect.poll(async () => (await api.raw("get", `${ROOT}/unseen`)).body.count).toBe(0);
  // Без перезагрузки: вернулись на страницу — пометки «Новое» уже нет.
  await page.getByRole("link", { name: "Внимание" }).first().click();
  await expect(page).toHaveURL(/\/inbox$/);
  await expect(banner).toBeHidden();
  await page.getByRole("link", { name: "Что нового" }).click();
  await expect(note).toContainText("v3.83.");
  await expect(note.locator("button").first().getByText("Новое", { exact: true })).toBeHidden();
});

test("«×» убирает плашку насовсем, следующее обновление показывает её снова", async ({ page }) => {
  await publish("v3.84", "Кейс можно убрать из заказа");
  await page.goto("/");
  const banner = page.getByTestId("release-banner");
  const saved = page.waitForResponse((r) => r.url().endsWith(`${ROOT}/seen`));
  await banner.getByRole("button", { name: "Скрыть «Что нового»" }).click();
  await expect(banner).toBeHidden();
  expect((await saved).status()).toBe(204);
  await page.reload();
  await expect(page.getByRole("link", { name: "Что нового" })).toBeVisible();
  await expect(banner).toBeHidden();

  await publish("v3.85", "Быстрее открывается доска");
  await page.reload();
  await expect(banner).toContainText("Быстрее открывается доска");
});
