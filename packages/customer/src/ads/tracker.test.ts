import { beforeEach, describe, expect, it, vi } from "vitest";
import type { AdOpened, AdsApi } from "./api";
import { adParamsQuery, readAdParams, withoutAdParams } from "./params";
import { adConsentCell, adToldCell, adVisitCell, createAdTracker } from "./tracker";

const opened = (p: Partial<AdOpened> = {}): AdOpened => ({ touchId: "t1", events: false, target: "HOME", targetId: null, ...p });
const flush = () => new Promise((r) => setTimeout(r, 0));

function setup(res: Partial<AdOpened> = {}) {
  const open = vi.fn<AdsApi["open"]>(async () => opened(res));
  const update = vi.fn<AdsApi["update"]>(async () => undefined);
  return { open, update, ads: createAdTracker({ open, update }) };
}

beforeEach(() => {
  adVisitCell.write(null);
  adConsentCell.write(null);
  adToldCell.write(null);
});

describe("переход с рекламы", () => {
  it("без рекламы не уходит ни одного запроса", async () => {
    const { ads, open, update } = setup();
    ads.claim();
    ads.checkout();
    ads.login("l1");
    ads.view("p1");
    ads.cart("p1");
    await flush();
    expect(open).not.toHaveBeenCalled();
    expect(update).not.toHaveBeenCalled();
  });

  it("сообщения раньше ответа сервера ждут ключ перехода", async () => {
    const { ads, update } = setup();
    void ads.open({ code: "k3f9" });
    ads.login("l1");
    ads.claim();
    await flush();
    expect(update.mock.calls).toEqual([["t1", { loginId: "l1" }], ["t1", {}]]);
    ads.claim();
    await flush();
    expect(update).toHaveBeenCalledTimes(2);
  });

  it("нет связи: переход запоминается и записывается при следующем сообщении", async () => {
    const { ads, open, update } = setup();
    open.mockRejectedValueOnce(new Error("offline"));
    expect(await ads.open({ code: "k3f9" })).toBeNull();
    ads.checkout();
    await flush();
    expect(open).toHaveBeenLastCalledWith({ code: "k3f9" });
    expect(update).toHaveBeenCalledWith("t1", { checkout: true });
  });

  it("повторный заход передаёт прежний ключ; не реклама прежний переход не стирает", async () => {
    const { ads, open, update } = setup();
    await ads.open({ code: "a" });
    open.mockResolvedValueOnce(opened({ touchId: null }));
    await ads.open({ code: "newsletter" });
    expect(open).toHaveBeenLastCalledWith({ code: "newsletter", previous: "t1" });
    ads.checkout();
    await flush();
    expect(update).toHaveBeenCalledWith("t1", { checkout: true });
  });

  it("через неделю переход забывается", async () => {
    const { ads, update } = setup();
    adVisitCell.write(JSON.stringify({ id: "t1", at: Date.now() - 8 * 86_400_000, events: true }));
    ads.checkout();
    await flush();
    expect(update).not.toHaveBeenCalled();
  });
});

describe("события без вопроса", () => {
  const events = (update: ReturnType<typeof setup>["update"]) => update.mock.calls.map((c) => c[1]);

  it("товар, открытый раньше ответа сервера, уходит один раз; дальше — корзина и следующие товары", async () => {
    const { ads, update } = setup({ events: true });
    ads.view("p1");
    void ads.open({ ttclid: "x" });
    ads.cart("p1");
    await flush();
    ads.view("p2");
    await flush();
    expect(events(update).filter((e) => e.event === "VIEW").map((e) => e.productId)).toEqual(["p1", "p2"]);
    expect(events(update).filter((e) => e.event === "CART")).toHaveLength(1);
  });

  it("сервер события не шлёт: просмотры и корзина не уходят", async () => {
    const { ads, update } = setup();
    await ads.open({ code: "a" });
    ads.view("p1");
    ads.cart("p1");
    await flush();
    expect(update).not.toHaveBeenCalled();
  });

  it("нет связи: просмотр уходит один раз, когда переход записался", async () => {
    const { ads, open, update } = setup({ events: true });
    open.mockRejectedValueOnce(new Error("offline"));
    await ads.open({ ttclid: "x" });
    ads.view("p1");
    await flush();
    expect(events(update)).toEqual([{ event: "VIEW", productId: "p1" }]);
  });

  it("отказ действует и для следующего перехода: сервер узнаёт о нём сразу", async () => {
    const { ads, open, update } = setup({ events: true });
    await ads.open({ ttclid: "x" });
    ads.consent(false);
    await flush();
    open.mockResolvedValueOnce(opened({ touchId: "t2", events: true }));
    await ads.open({ ttclid: "y" });
    ads.view("p1");
    ads.cart("p1");
    await flush();
    expect(open).toHaveBeenLastCalledWith({ ttclid: "y", previous: "t1", refused: true });
    expect(update.mock.calls).toEqual([["t1", { consent: false }]]);
  });

  it("отказ гостя доходит до всех его переходов, хотя «да» он не говорил", async () => {
    const { ads, open, update } = setup({ events: true });
    await ads.open({ ttclid: "x" });
    open.mockResolvedValueOnce(opened({ touchId: "t2", events: true }));
    await ads.open({ ttclid: "y" });
    ads.consent(false);
    await flush();
    expect(update.mock.calls).toEqual([["t1", { consent: false }], ["t2", { consent: false }]]);
  });
});

describe("отказ доходит до сервера", () => {
  const refusals = (update: ReturnType<typeof setup>["update"]) => update.mock.calls.filter((c) => c[1].consent === false).map((c) => c[0]);

  it("по всем переходам, где было «да», и через неделю", async () => {
    const { ads, open, update } = setup({ events: true });
    await ads.open({ ttclid: "x" });
    ads.consent(true);
    await flush();
    open.mockResolvedValueOnce(opened({ touchId: "t2", events: true }));
    await ads.open({ ttclid: "y" });
    await flush();
    adVisitCell.write(null);
    ads.consent(false);
    await flush();
    expect(refusals(update)).toEqual(["t1", "t2"]);
  });

  it("после сбоя сети повторяется при следующем открытии, а дошедший — нет", async () => {
    const { ads, update } = setup({ events: true });
    await ads.open({ ttclid: "x" });
    ads.consent(true);
    await flush();
    update.mockRejectedValueOnce(new Error("offline"));
    ads.consent(false);
    await flush();
    ads.resume();
    await flush();
    ads.resume();
    await flush();
    expect(refusals(update)).toEqual(["t1", "t1"]);
  });

  it("передумал обратно, пока отказ не дошёл: resume согласие не отменяет", async () => {
    const { ads, update } = setup({ events: true });
    await ads.open({ ttclid: "x" });
    ads.consent(false);
    ads.consent(true);
    await flush();
    ads.resume();
    await flush();
    expect(update.mock.calls.at(-1)?.[1]).toEqual({ consent: true });
  });
});

describe("ответы подряд на медленной сети", () => {
  const answers = (update: ReturnType<typeof setup>["update"]) => update.mock.calls.map((c) => c[1].consent).filter((c) => c !== undefined);

  it("«да», потом «нет», пока переход записывается: последним уходит отказ", async () => {
    const { ads, open, update } = setup();
    let done: (v: AdOpened) => void = () => {};
    open.mockReturnValueOnce(new Promise<AdOpened>((r) => (done = r)));
    void ads.open({ ttclid: "x" });
    ads.consent(true);
    ads.consent(false);
    done(opened({ events: true }));
    await flush();
    expect(answers(update).at(-1)).toBe(false);
  });

  it("«нет» ещё в пути, потом «да», потом снова «нет»: отказ доходит последним", async () => {
    const { ads, update } = setup({ events: true });
    await ads.open({ ttclid: "x" });
    let done: () => void = () => {};
    update.mockReturnValueOnce(new Promise<void>((r) => (done = r)));
    ads.consent(false);
    await flush();
    ads.consent(true);
    done();
    await flush();
    expect(answers(update)).toEqual([false, true]);
    ads.consent(false);
    await flush();
    expect(answers(update).at(-1)).toBe(false);
  });
});

describe("сбой сети", () => {
  it("двое ждут один повтор: переход записывается один раз", async () => {
    const { ads, open } = setup();
    open.mockRejectedValueOnce(new Error("offline"));
    void ads.open({ code: "a" });
    ads.login("l1");
    ads.claim();
    await flush();
    expect(open).toHaveBeenCalledTimes(2);
  });
  it("просроченный переход стирается из браузера", () => {
    const { ads } = setup();
    adVisitCell.write(JSON.stringify({ id: "t1", at: Date.now() - 8 * 86_400_000, events: true }));
    ads.resume();
    expect(adVisitCell.read()).toBeNull();
  });
});

describe("метка в адресе", () => {
  it("узнаёт рекламу и не трогает остальное", () => {
    expect(readAdParams("?utm_source=tiktok&utm_content=k3f9&ttclid=E.C.P")).toEqual({ code: "k3f9", ttclid: "E.C.P", source: "tiktok" });
    expect(readAdParams("?utm_source=TikTok")).toEqual({ code: null, ttclid: null, source: "TikTok" });
    expect(readAdParams("?utm_source=google&q=x")).toBeNull();
    expect(readAdParams("")).toBeNull();
  });
  it("cookie несёт только метку, адрес остаётся без неё", () => {
    expect(adParamsQuery("?q=мышь&utm_content=k3f9&utm_medium=paid")).toBe("utm_content=k3f9");
    expect(adParamsQuery("?q=x")).toBeNull();
    expect(withoutAdParams("?q=x&utm_source=tiktok&utm_medium=paid&utm_content=k&ttclid=1&page=2")).toBe("?q=x&page=2");
    expect(withoutAdParams("?ttclid=1")).toBe("");
  });
});
