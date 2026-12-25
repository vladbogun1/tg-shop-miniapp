/**
 * «Настройки → Оплата» (/settings/payment, вкладка «Способы оплаты»; старый /payment редиректит). Payment is online only (monobank): the screen shows whether the acquiring is
 * connected and lists the payment options (full online, or an online prepayment + наложка). The
 * old card/IBAN requisites are gone. Switching off every option is refused (checkout would stop),
 * and a prepayment option needs its amount. Checked in the UI and on the server.
 */
import { expect, test } from "../lib/test";

test("статус monobank вверху, реквизитов больше нет", async ({ page, api }) => {
  await page.goto("/settings/payment");
  const card = page.getByRole("region", { name: "Эквайринг monobank" });
  await expect(card).toBeVisible();

  const status = (await api.raw("get", "/api/admin/payments/monobank/status")).body as unknown as {
    enabled: boolean;
    merchantName?: string | null;
    error?: string | null;
    lastWebhookAt?: string | null;
  };
  if (!status.enabled) {
    // The e2e stack runs without MONOBANK_TOKEN.
    await expect(card).toContainText("Не настроено");
    await expect(card).toContainText("MONOBANK_TOKEN");
  } else if (status.error) {
    await expect(card).toContainText("Ошибка");
  } else {
    await expect(card).toContainText("Подключено");
    if (status.merchantName) await expect(card).toContainText(status.merchantName);
  }
  await expect(card).toContainText(status.lastWebhookAt ? "Последний вебхук" : "Вебхуков от monobank ещё не было");

  // Every option is paid online; the requisites editor is gone (and so is its endpoint).
  // Rows are compact: open them one by one (the editor shows how much is paid online).
  const rows = page.getByRole("button", { name: /^Изменить способ/ });
  await expect(rows).toHaveCount(3);
  let wholeOnline = 0;
  let withPrepay = 0;
  for (let i = 0; i < 3; i++) {
    await rows.nth(i).click();
    await expect(rows.nth(i)).toHaveAttribute("aria-expanded", "true");
    // The row's own description repeats these words; the open editor's summary is the line that starts with them.
    // The previous row's editor folds away for a moment: wait until exactly one summary is on screen.
    const summary = page.getByText(/^(Вся сумма заказа онлайн через monobank\.|Онлайн сейчас:.*остаток — наложкой при получении\.)$/);
    await expect(summary).toHaveCount(1);
    if ((await summary.innerText()).startsWith("Вся сумма")) wholeOnline++;
    else withPrepay++;
  }
  expect([wholeOnline, withPrepay]).toEqual([1, 2]);
  await expect(page.getByLabel("Номер карты")).toHaveCount(0);
  await expect(page.getByRole("textbox", { name: /^IBAN/ })).toHaveCount(0);
  expect((await api.raw("get", "/api/admin/payment-requisites")).status).not.toBe(200);
});

test("предоплате нужна сумма", async ({ page }) => {
  await page.goto("/settings/payment");
  const save = page.getByRole("button", { name: "Сохранить" });
  const prepay = page.getByRole("switch", { name: "Предоплата + наложка", exact: true });
  await expect(page.getByText("Все изменения сохранены")).toBeVisible();

  // «Полная оплата онлайн» → prepayment without an amount: cannot be saved.
  await page.getByRole("button", { name: /^Изменить способ/ }).nth(2).click();
  await expect(prepay).toHaveCount(1);
  await prepay.click();
  await expect(
    page.getByText("Укажите сумму предоплаты — её покупатель оплатит онлайн")
  ).toBeVisible();
  await expect(save).toBeDisabled();

  await prepay.click();
  await expect(page.getByText("Все изменения сохранены")).toBeVisible();
});

test("нельзя выключить все способы оплаты", async ({ page, api }) => {
  await page.goto("/settings/payment");
  const save = page.getByRole("button", { name: "Сохранить" });
  const visible = page.getByRole("switch", { name: "Показывать покупателям", exact: true });
  await expect(visible).toHaveCount(3);

  for (let i = 0; i < 3; i++) await visible.nth(i).click();
  await expect(page.getByText("Все способы выключены — оформить заказ будет нельзя.")).toBeVisible();
  await expect(
    page.getByText("Включите хотя бы один способ оплаты — иначе покупатели не смогут оформить заказ")
  ).toBeVisible();
  await expect(save).toBeDisabled();

  // One back on → savable again; back to the original state → nothing to save.
  await visible.nth(1).click();
  await expect(save).toBeEnabled();
  await visible.nth(0).click();
  await visible.nth(2).click();
  await expect(page.getByText("Все изменения сохранены")).toBeVisible();

  // Server side: a list with no active option is a 400 and changes nothing.
  const options = (await api.raw("get", "/api/admin/payment-options?includeInactive=true")).body as unknown as Record<
    string,
    unknown
  >[];
  const res = await api.raw(
    "put",
    "/api/admin/payment-options",
    options.map((o) => ({ ...o, active: false }))
  );
  expect(res.status).toBe(400);
  const still = (await api.raw("get", "/api/admin/payment-options")).body as unknown as unknown[];
  expect(still).toHaveLength(3);
});

test("старый адрес /payment ведёт в «Настройки → Оплата» с сохранением query; вкладка «Параметры»", async ({ page }) => {
  await page.goto("/payment?from=old");
  await expect(page).toHaveURL(/\/settings\/payment\?from=old$/);
  await expect(page.getByRole("tab", { name: "Способы оплаты" })).toHaveAttribute("aria-selected", "true");
  await expect(page.getByRole("region", { name: "Эквайринг monobank" })).toBeVisible();

  await page.getByRole("tab", { name: /^Параметры/ }).click();
  await expect(page).toHaveURL(/\/settings\/payment\?tab=params$/);
  await expect(page.getByRole("region", { name: "Эквайринг monobank" })).toBeHidden();
});

test("список с сервера обновился (вернулась связь), а правки не сохранены: форма не затирается", async ({ page }) => {
  test.setTimeout(60_000);
  await page.goto("/settings/payment");
  const save = page.getByRole("button", { name: "Сохранить" });
  const visible = page.getByRole("switch", { name: "Показывать покупателям", exact: true });
  await expect(visible).toHaveCount(3);
  await expect(page.getByText("Все изменения сохранены")).toBeVisible();

  await visible.nth(1).click(); // an unsaved edit: one option off
  await expect(save).toBeEnabled();

  // Another admin changed the list in the meantime: the next fetch brings different data.
  await page.route("**/api/admin/payment-options?includeInactive=true", async (route) => {
    const res = await route.fetch();
    const body = (await res.json()) as { title: string }[];
    body[0] = { ...body[0], title: `${body[0].title} (другой админ)` };
    await route.fulfill({ response: res, json: body });
  });
  await page.waitForTimeout(15_500); // the list is fresh for 15 s (ADMIN_STALE_MS): until then reconnecting does not refetch
  const refetched = page.waitForResponse((r) => r.url().includes("/api/admin/payment-options?includeInactive=true"));
  await page.evaluate(() => {
    window.dispatchEvent(new Event("offline"));
    window.dispatchEvent(new Event("online")); // react-query refetches stale queries on reconnect (focus refetch is off in makeQueryClient)
  });
  await refetched;

  await page.waitForTimeout(500); // the effect that used to overwrite the form runs right after the data arrives
  await expect(save).toBeEnabled();
  await expect(page.getByText("Все изменения сохранены")).toHaveCount(0);

  // «Отменить» returns to what the SERVER has now (including the other admin's change), not to the form's old base:
  // otherwise the next save would overwrite that change.
  await page.getByRole("button", { name: "Отменить" }).click();
  await expect(page.getByText("Все изменения сохранены")).toBeVisible();
  await expect(page.getByText("(другой админ)").first()).toBeVisible();
});
