import { describe, expect, it } from "vitest";
import { boxError, documentsOffered, formFrom, goodsWeightG, presetMatches, presetPatch, submitBlocked, successMessage, toOptions } from "./shipment-form";
import type { Packing, Shipment, ShipmentPreview } from "./types";

const shipment = (over: Partial<Shipment> = {}): Shipment => ({
  ttn: "1",
  origin: "API",
  stage: "CREATED",
  serviceType: null,
  codMinor: 0,
  arrivedAt: null,
  createdAt: null,
  deliveryCostMinor: null,
  handedOver: false,
  heightMm: null,
  lastEventAt: null,
  lastPolledAt: null,
  lengthMm: null,
  pollError: null,
  printedAt: null,
  receivedAt: null,
  returnTtn: null,
  scheduledDelivery: null,
  staleReasons: [],
  statusCode: null,
  statusText: null,
  storagePaidFrom: null,
  trackingUrl: null,
  weightG: null,
  widthMm: null,
  ...over,
});

/** Сервер шлёт null, когда ТТН ещё нет; у сгенерированного типа поле без `| null`. */
const NO_SHIPMENT = null as unknown as Shipment;

const preview = (over: Partial<ShipmentPreview> = {}): ShipmentPreview => ({
  npAccount: null,
  orderId: "o1",
  shortId: "ab12",
  orderStatus: "APPROVED",
  serviceType: "WarehouseWarehouse",
  recipientLastName: "Шевченко",
  recipientFirstName: "Тарас",
  recipientMiddleName: "",
  recipientPhone: "380000000000",
  cityName: "Київ",
  destination: "Відділення №1",
  description: "Аксесуари",
  date: "2026-11-12",
  estimateMinor: 0,
  codFeeMinor: 0,
  payer: "Recipient",
  existing: NO_SHIPMENT,
  senderWarehouseRef: "w1",
  senderWarehouses: [],
  parcel: {
    weightG: 600,
    lengthMm: 200,
    widthMm: 150,
    heightMm: 100,
    seats: [{ box: "", weightG: 600, lengthMm: 200, widthMm: 150, heightMm: 100 }],
    source: "товары",
    packMinor: 0,
    documents: false,
  },
  presets: [],
  declaredMinor: 150000,
  codMinor: 0,
  collectCod: false,
  problems: [],
  warnings: [],
  unpaid: false,
  amountDueMinor: 0,
  dryRun: true,
  ...over,
});

describe("форма ТТН", () => {
  it("из предпросмотра: см, гривны, получатель", () => {
    const f = formFrom(preview(), false);
    expect(f).toMatchObject({ sender: "w1", weight: "600", l: "20", w: "15", h: "10", declared: "1500", last: "Шевченко", first: "Тарас" });
  });
  it("правка берёт вес и коробку самой ТТН", () => {
    const p = preview({ existing: shipment({ weightG: 900, lengthMm: 300, widthMm: 200, heightMm: 100 }) });
    expect(formFrom(p, true)).toMatchObject({ weight: "900", l: "30" });
    expect(formFrom(p, false)).toMatchObject({ weight: "600", l: "20" });
  });
  it("многоместная ТТН: места из самой ТТН уходят снова, одно место — нет", () => {
    const seats = [
      { weightG: 850, lengthMm: 400, widthMm: 240, heightMm: 80, box: "Коробка 5 кг · 8 см" },
      { weightG: 700, lengthMm: 490, widthMm: 420, heightMm: 10, box: null },
    ];
    const packing = { seats } as unknown as Packing;
    const p = preview({ existing: shipment({ weightG: 1550, lengthMm: 400, widthMm: 240, heightMm: 80, packing }) });
    expect(formFrom(p, true).seats).toHaveLength(2);
    expect(formFrom(p, false).seats).toHaveLength(2); // «Пересоздать» тоже не сжимает места
    expect(toOptions(formFrom(p, true)).seats?.[1]).toMatchObject({ weightG: 700, lengthMm: 490 });
    const one = preview({ existing: shipment({ packing: { seats: [seats[0]] } as unknown as Packing }) });
    expect(formFrom(one, true).seats).toBeNull();
    expect(toOptions(formFrom(preview(), false)).seats).toBeNull();
  });
  it("частичная коробка — ошибка и стороны не уходят", () => {
    const f = { ...formFrom(preview(), false), h: "" };
    expect(boxError(f)).not.toBeNull();
    expect(toOptions(f)).toMatchObject({ lengthMm: null, widthMm: null, heightMm: null });
    expect(boxError({ l: "", w: "", h: "" })).toBeNull();
  });
  it("в опции: мм, копейки, пусто → null", () => {
    const o = toOptions({ ...formFrom(preview(), false), declared: "", description: "  ", middle: "" });
    expect(o).toMatchObject({ weightG: 600, lengthMm: 200, declaredMinor: null, description: null, recipientMiddleName: null });
  });
  it("заготовка совпадает со сторонами", () => {
    expect(presetMatches({ l: "20", w: "15", h: "10" }, { name: "S", lengthMm: 200, widthMm: 150, heightMm: 100, tareG: 0, packMinor: 0 })).toBe(true);
    expect(presetMatches({ l: "21", w: "15", h: "10" }, { name: "S", lengthMm: 200, widthMm: 150, heightMm: 100, tareG: 0, packMinor: 0 })).toBe(false);
  });
  it("«Документи» — одно место до 1 кг", () => {
    const f = formFrom(preview(), false);
    expect(documentsOffered(f, preview())).toBe(true);
    expect(documentsOffered({ ...f, weight: "1500" }, preview())).toBe(false);
  });
});

describe("можно ли сохранить", () => {
  const form = formFrom(preview(), false);
  const base = { form, preview: preview(), mode: "create" as const, loading: false, loadError: null };
  it("всё в порядке", () => expect(submitBlocked(base)).toBe(false));
  it("пересчёт или ошибка", () => {
    expect(submitBlocked({ ...base, loading: true })).toBe(true);
    expect(submitBlocked({ ...base, loadError: "x" })).toBe(true);
  });
  it("проблемы блокируют", () => expect(submitBlocked({ ...base, preview: preview({ problems: ["нет телефона"] }) })).toBe(true));
  it("неоплаченный — только с галочкой", () => {
    const p = preview({ unpaid: true });
    expect(submitBlocked({ ...base, preview: p })).toBe(true);
    expect(submitBlocked({ ...base, preview: p, form: { ...form, allowUnpaid: true } })).toBe(false);
    expect(submitBlocked({ ...base, preview: p, mode: "edit" })).toBe(false);
  });
  it("уже есть ТТН — создать нельзя", () => {
    const p = preview({ existing: shipment() });
    expect(submitBlocked({ ...base, preview: p })).toBe(true);
    expect(submitBlocked({ ...base, preview: p, mode: "remake" })).toBe(false);
  });
});

describe("тост итога", () => {
  it("создание, новый номер, тот же номер", () => {
    expect(successMessage("create", null, { ttn: "2", printedAt: null })).toBe("ТТН 2 создана");
    expect(successMessage("remake", "1", { ttn: "2", printedAt: null })).toContain("Старая ТТН 1 удалена, новая — 2");
    expect(successMessage("edit", "1", { ttn: "1", printedAt: null })).toContain("ТТН 1 обновлена — напечатайте");
  });
});

describe("заготовка коробки меняет и вес", () => {
  const box = (name: string, tareG: number, l = 300, w = 200, h = 100) => ({ name, lengthMm: l, widthMm: w, heightMm: h, tareG, packMinor: 0 });
  const big = box("Коробка 10 кг", 450, 400, 300, 200);
  const flat = box("Плоская", 80, 350, 250, 30);
  const presets = [big, flat];
  const seat = (b: string, weightG: number) => ({ box: b, weightG, lengthMm: 400, widthMm: 300, heightMm: 200 });

  it("тара прежней коробки снимается, новой — добавляется (ТТН …721066)", () => {
    const p = preview({ parcel: { ...preview().parcel, weightG: 750, seats: [seat("Коробка 10 кг", 750)] }, presets });
    expect(goodsWeightG(p, presets)).toBe(300);
    expect(presetPatch(p, presets, flat)).toEqual({ weight: "380", l: "35", w: "25", h: "3" });
  });
  it("несколько мест — тара каждого", () => {
    const p = preview({ parcel: { ...preview().parcel, weightG: 1600, seats: [seat("Коробка 10 кг", 1000), seat("Плоская", 600)] }, presets });
    expect(goodsWeightG(p, presets)).toBe(1600 - 450 - 80);
  });
  it("место без коробки или с незнакомым именем — без тары", () => {
    const p = preview({ parcel: { ...preview().parcel, weightG: 600, seats: [seat("", 300), seat("Старая", 300)] }, presets });
    expect(goodsWeightG(p, presets)).toBe(600);
  });
  it("правка: считается по предпросмотру, а не по весу ТТН в форме", () => {
    const p = preview({
      parcel: { ...preview().parcel, weightG: 750, seats: [seat("Коробка 10 кг", 750)] },
      presets,
      existing: shipment({ weightG: 5000 }),
    });
    expect(formFrom(p, true).weight).toBe("5000");
    expect(presetPatch(p, presets, big).weight).toBe("750");
  });
});
