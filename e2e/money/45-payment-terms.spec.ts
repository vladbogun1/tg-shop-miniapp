/**
 * «Изменить оплату»: a prepaid order is switched to the full online payment. Until the buyer pays the rest the
 * parcel does not go; after the bank's webhook it does, with nothing left to collect on delivery.
 */
import { PAYMENT_OPTION, PRODUCT, money } from "../lib/seed";
import { expect, openOrderFromBoard, test } from "./fixtures";

const TOTAL = 34_900;
const PREPAY = 10_000;
const REST = TOTAL - PREPAY;

test("предоплата → полная онлайн: отправка ждёт доплату, после вебхука наложка 0", async ({ page, api, money: m }) => {
  const p = await m.buyOnline([{ productId: PRODUCT.cap, quantity: 1 }], PAYMENT_OPTION.prepay100);
  expect(p.amountMinor).toBe(PREPAY);
  expect(await m.mono.webhook(p.invoiceId)).toBe(200);
  expect((await api.raw("patch", `/api/admin/orders/${p.orderId}/status`, { status: "APPROVED" })).status).toBe(200);

  const drawer = await openOrderFromBoard(page, p.orderId, p.buyerName);
  await drawer.getByRole("button", { name: "Изменить оплату" }).click();
  const modal = page.getByRole("dialog", { name: "Изменить оплату" });
  // The default: everything online, but the parcel may still go with наложка.
  await expect(modal).toContainText("Заказ можно отправлять сразу");

  await modal.getByRole("button", { name: "Своя сумма онлайн" }).click();
  await modal.getByLabel(/Сколько оплатить онлайн/).fill("1000");
  await expect(modal).toContainText("Сумма не подходит");
  await modal.getByLabel(/Сколько оплатить онлайн/).fill("50");
  await expect(modal).toContainText(money(REST - 5_000));

  await modal.getByRole("button", { name: /Всё онлайн/ }).click();
  await modal.getByRole("button", { name: "Не отправлять, ждать" }).click();
  await expect(modal).toContainText("Отправить можно будет только после доплаты");
  await modal.getByRole("button", { name: "Сохранить и сообщить" }).click();
  await expect(modal).toBeHidden();
  await expect(drawer).toContainText(`Ждём онлайн ${money(REST)}`);

  const due = await p.buyer.order(p.orderId);
  expect(due.amountDueMinor).toBe(REST);
  const ship = { status: "SHIPPED", trackingNumber: "20450000000045" };
  const early = await api.raw("patch", `/api/admin/orders/${p.orderId}/status`, ship);
  expect(early.status).toBeGreaterThanOrEqual(400);

  const top = await p.buyer.startPayment(p.orderId);
  expect(top.amountMinor).toBe(REST);
  expect(await m.mono.webhook(top.invoiceId)).toBe(200);
  const paid = await api.order(p.orderId);
  expect(paid).toMatchObject({ paid: true, receivedMinor: TOTAL });
  expect((await p.buyer.order(p.orderId)).amountDueMinor).toBe(0);
  expect((await api.raw("patch", `/api/admin/orders/${p.orderId}/status`, ship)).status).toBe(200);
});

test("пока окно было открыто, покупатель доплатил: старый выбор не сохраняется", async ({ api, money: m }) => {
  const p = await m.buyOnline([{ productId: PRODUCT.socks, quantity: 3 }], PAYMENT_OPTION.prepay100);
  expect(await m.mono.webhook(p.invoiceId)).toBe(200);
  const stale = await api.raw("post", `/api/admin/orders/${p.orderId}/payment-terms`, {
    mode: "FULL",
    optional: false,
    receivedMinor: 0,
  });
  expect(stale.status).toBe(409);
  expect((await p.buyer.order(p.orderId)).amountDueMinor).toBe(0);
});
