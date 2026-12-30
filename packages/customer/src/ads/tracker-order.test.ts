import { beforeEach, describe, expect, it, vi } from "vitest";
import type { AdOpened, AdsApi } from "./api";
import { adConsentCell, adOrderCell, adToldCell, adUnsentCell, adVisitCell, createAdTracker } from "./tracker";

const opened = (p: Partial<AdOpened> = {}): AdOpened => ({ touchId: "t1", events: false, target: "HOME", targetId: null, ...p });
const flush = () => new Promise((r) => setTimeout(r, 0));

function setup() {
  const open = vi.fn<AdsApi["open"]>(async () => opened());
  const update = vi.fn<AdsApi["update"]>(async () => undefined);
  const choose = vi.fn<AdsApi["choose"]>(async (b) => ({ refused: b.refused === true, account: false }));
  return { open, update, choose, ads: createAdTracker({ open, update, choose }) };
}

beforeEach(() => {
  for (const cell of [adVisitCell, adConsentCell, adToldCell, adUnsentCell, adOrderCell]) cell.write(null);
});

describe("заказ без входа", () => {
  it("уходит вместе с переходом; без рекламы — ни одного запроса", async () => {
    const { ads, update } = setup();
    ads.ordered("o0");
    await flush();
    expect(update).not.toHaveBeenCalled();
    void ads.open({ code: "a" });
    ads.ordered("o1");
    await flush();
    expect(update.mock.calls).toEqual([["t1", { orderId: "o1" }]]);
    ads.resume();
    await flush();
    expect(update).toHaveBeenCalledTimes(1);
  });

  it("нет связи: досылается при следующем открытии, один раз", async () => {
    const { ads, update } = setup();
    await ads.open({ code: "a" });
    update.mockRejectedValueOnce(new Error("offline"));
    ads.ordered("o1");
    await flush();
    ads.resume();
    await flush();
    ads.resume();
    await flush();
    expect(update.mock.calls).toEqual([["t1", { orderId: "o1" }], ["t1", { orderId: "o1" }]]);
  });

  it("недосланный заказ остаётся за своим переходом, даже если человек пришёл с новой рекламы", async () => {
    const { ads, open, update } = setup();
    await ads.open({ code: "a" });
    update.mockRejectedValueOnce(new Error("offline"));
    ads.ordered("o1");
    await flush();
    open.mockResolvedValueOnce(opened({ touchId: "t2" }));
    await ads.open({ code: "b" });
    ads.resume();
    await flush();
    expect(update).toHaveBeenLastCalledWith("t1", { orderId: "o1" });
    ads.resume();
    await flush();
    expect(update).toHaveBeenCalledTimes(2);
  });

  it("отказ идёт вместе с заказом; ответ аккаунта неизвестен — заказ ждёт", async () => {
    const { ads, update, choose } = setup();
    await ads.open({ code: "a" });
    adConsentCell.write("0");
    choose.mockRejectedValueOnce(new Error("offline"));
    ads.ordered("o1");
    await flush();
    expect(update).not.toHaveBeenCalled();
    choose.mockResolvedValue({ refused: true, account: true });
    ads.resume();
    await flush();
    expect(update.mock.calls).toEqual([["t1", { orderId: "o1", consent: false }]]);
  });

  it("отказался в аккаунте, вышел и заказал гостем: заказ уходит вместе с отказом", async () => {
    const { ads, update } = setup();
    await ads.open({ code: "a" });
    adConsentCell.write("0");
    ads.ordered("o1");
    await flush();
    expect(update.mock.calls).toEqual([["t1", { orderId: "o1", consent: false }]]);
  });

  it("второй заказ не стирает первый, пока тот не дошёл", async () => {
    const { ads, update } = setup();
    await ads.open({ code: "a" });
    update.mockRejectedValue(new Error("offline"));
    ads.ordered("o1");
    await flush();
    ads.ordered("o2");
    await flush();
    update.mockReset();
    ads.resume();
    await flush();
    expect(update.mock.calls).toEqual([["t1", { orderId: "o1" }], ["t1", { orderId: "o2" }]]);
    expect(adOrderCell.read()).toBeNull();
  });

  it("отказ гостя, ещё не дошедший до аккаунта, уходит вместе с заказом", async () => {
    const { ads, update } = setup();
    await ads.open({ code: "a" });
    ads.consent(false);
    await flush();
    ads.ordered("o1");
    await flush();
    expect(update.mock.calls).toEqual([["t1", { orderId: "o1", consent: false }]]);
  });
});
