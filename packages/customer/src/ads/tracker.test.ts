import { beforeEach, describe, expect, it, vi } from "vitest";
import { keepingAccount, type AdOpened, type AdsApi } from "./api";
import { adParamsQuery, readAdParams, withoutAdParams } from "./params";
import { adConsentCell, adToldCell, adUnsentCell, adVisitCell, createAdTracker } from "./tracker";

const opened = (p: Partial<AdOpened> = {}): AdOpened => ({ touchId: "t1", events: false, target: "HOME", targetId: null, ...p });
const flush = () => new Promise((r) => setTimeout(r, 0));

function setup(res: Partial<AdOpened> = {}) {
  const open = vi.fn<AdsApi["open"]>(async () => opened(res));
  const update = vi.fn<AdsApi["update"]>(async () => undefined);
  const choose = vi.fn<AdsApi["choose"]>(async (b) => ({ refused: b.refused === true, account: false }));
  return { open, update, choose, ads: createAdTracker({ open, update, choose }) };
}

beforeEach(() => {
  adVisitCell.write(null);
  adConsentCell.write(null);
  adToldCell.write(null);
  adUnsentCell.write(null);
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
    const { ads, open, update, choose } = setup({ events: true });
    await ads.open({ ttclid: "x" });
    ads.consent(false);
    await flush();
    open.mockResolvedValueOnce(opened({ touchId: "t2", events: true }));
    await ads.open({ ttclid: "y" });
    ads.view("p1");
    ads.cart("p1");
    await flush();
    expect(open).toHaveBeenLastCalledWith({ ttclid: "y", previous: "t1", refused: true });
    expect(choose.mock.calls).toEqual([[{ refused: true, touchIds: ["t1"] }]]);
    expect(update).not.toHaveBeenCalled();
    ads.checkout();
    await flush();
    expect(update.mock.calls).toEqual([["t2", { checkout: true, consent: false }]]);
  });

  it("отказ гостя доходит до всех его переходов, хотя «да» он не говорил", async () => {
    const { ads, open, choose } = setup({ events: true });
    await ads.open({ ttclid: "x" });
    open.mockResolvedValueOnce(opened({ touchId: "t2", events: true }));
    await ads.open({ ttclid: "y" });
    ads.consent(false);
    await flush();
    expect(choose.mock.calls).toEqual([[{ refused: true, touchIds: ["t1", "t2"] }]]);
  });
});

describe("ответ доходит до сервера", () => {
  const said = (choose: ReturnType<typeof setup>["choose"]) =>
    choose.mock.calls.map((c) => c[0].refused).filter((r) => r !== undefined);

  it("без перехода с рекламы: отказ вошедшего нужен другим его устройствам", async () => {
    const { ads, choose } = setup();
    ads.consent(false);
    await flush();
    expect(choose.mock.calls).toEqual([[{ refused: true, touchIds: [] }]]);
  });

  it("отвечал гостем: после входа ответ уходит ещё раз, уже для аккаунта, и больше не повторяется", async () => {
    const { ads, choose } = setup();
    ads.consent(false);
    await flush();
    choose.mockResolvedValueOnce({ refused: true, account: true });
    ads.claim();
    await flush();
    ads.claim();
    ads.resume();
    await flush();
    expect(said(choose)).toEqual([true, true]);
  });

  it("отказ после сбоя сети повторяется при следующем открытии", async () => {
    const { ads, choose } = setup({ events: true });
    choose.mockRejectedValueOnce(new Error("offline"));
    ads.consent(false);
    await flush();
    ads.resume();
    await flush();
    ads.resume();
    await flush();
    expect(said(choose)).toEqual([true, true]);
  });

  it.each(["гостем", "без сети"])("«можно» %s не досылается: оно сняло бы более новый отказ аккаунта", async (how) => {
    const { ads, choose } = setup({ events: true });
    ads.consent(false);
    await flush();
    if (how === "без сети") choose.mockRejectedValueOnce(new Error("offline"));
    ads.consent(true);
    await flush();
    ads.resume();
    ads.claim();
    await flush();
    expect(said(choose)).toEqual([true, false]);
  });

  it("разрешил на другом устройстве: старый отказ отсюда больше не действует", async () => {
    const { ads, choose, open } = setup();
    adConsentCell.write("0");
    choose.mockResolvedValueOnce({ refused: false, account: true });
    ads.claim();
    await flush();
    expect(adConsentCell.read()).toBeNull();
    await ads.open({ ttclid: "x" });
    expect(open.mock.calls[0]?.[0].refused).toBeUndefined();
  });

  it("гостю сервер об аккаунте не скажет: отказ в браузере остаётся", async () => {
    const { ads } = setup();
    adConsentCell.write("0");
    ads.sync();
    await flush();
    expect(adConsentCell.read()).toBe("0");
  });

  it("ответы подряд: последним уходит последний", async () => {
    const { ads, choose } = setup({ events: true });
    await ads.open({ ttclid: "x" });
    let done: () => void = () => {};
    choose.mockReturnValueOnce(new Promise((r) => (done = () => r({ refused: true, account: true }))));
    ads.consent(false);
    await flush();
    ads.consent(true);
    done();
    await flush();
    ads.consent(false);
    await flush();
    expect(said(choose)).toEqual([true, false, true]);
  });

  it("отказ, пока переход записывается, его не минует", async () => {
    const { ads, open, update, choose } = setup();
    let done: (v: AdOpened) => void = () => {};
    open.mockReturnValueOnce(new Promise<AdOpened>((r) => (done = r)));
    ads.view("p1");
    void ads.open({ ttclid: "x" });
    ads.consent(false);
    done(opened({ events: true }));
    await flush();
    expect(choose.mock.calls).toEqual([[{ refused: true, touchIds: ["t1"] }]]);
    expect(update).not.toHaveBeenCalled();
  });

  it("отказ с другого устройства виден и здесь", async () => {
    const { ads, choose } = setup();
    choose.mockResolvedValueOnce({ refused: true, account: true });
    ads.sync();
    await flush();
    expect(adConsentCell.read()).toBe("0");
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

describe("отказались в соседней вкладке, а эта помнит прежнее значение", () => {
  it.each([null, "1"])("в аккаунт уходит отказ, а не «можно» (помнит %s)", async (before) => {
    const { ads, choose, open } = setup();
    // Смонтированная настройка держит снимок ячейки: отказ из другой вкладки виден только по пометке «не дошёл».
    const stale = vi.spyOn(adConsentCell, "read").mockReturnValue(before);
    adUnsentCell.write("guest");
    ads.claim();
    await ads.open({ ttclid: "x" });
    await flush();
    stale.mockRestore();
    expect(choose.mock.calls[0]?.[0].refused).toBe(true);
    expect(open.mock.calls[0]?.[0].refused).toBe(true);
  });

  it("дошедший до аккаунта отказ больше не повторяется: разрешение с другого устройства победит", async () => {
    const { ads, choose } = setup();
    choose.mockResolvedValueOnce({ refused: true, account: true });
    const stale = vi.spyOn(adConsentCell, "read").mockReturnValue("1");
    adUnsentCell.write("guest");
    ads.claim();
    await flush();
    stale.mockRestore();
    expect([adConsentCell.read(), adUnsentCell.read()]).toEqual(["0", null]);
    choose.mockResolvedValueOnce({ refused: false, account: true });
    ads.claim();
    await flush();
    expect(choose.mock.calls.map((c) => c[0].refused)).toEqual([true, undefined]);
    expect(adConsentCell.read()).toBeNull();
  });
});

describe("вход сайта истёк: сервер отвечает как гостю", () => {
  const api = (accounts: boolean[]) => {
    const { open, update, choose } = setup();
    choose.mockImplementation(async () => ({ refused: false, account: accounts.shift() ?? false }));
    return { open, update, choose };
  };

  it.each([
    ["вошедший: вход обновляется, ответ уходит в аккаунт", true, [false, true], 2],
    ["гость: ничего не обновляется", false, [false], 1],
    ["вход жив: один запрос", true, [true], 1],
  ])("%s", async (_, signedIn, accounts, calls) => {
    const base = api([...accounts]);
    const refresh = vi.fn(async () => true);
    const res = await keepingAccount(base, () => signedIn, refresh).choose({ refused: true });
    expect(base.choose).toHaveBeenCalledTimes(calls);
    expect(refresh).toHaveBeenCalledTimes(calls - 1);
    expect(res.account).toBe(accounts.at(-1));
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

describe("отказ, который уже хранит аккаунт, — только копия: более новый ответ аккаунта побеждает", () => {
  /** Отказ здесь уже дошёл до аккаунта (или пришёл из него). */
  const copy = () => adConsentCell.write("0");
  const visitHere = () => adVisitCell.write(JSON.stringify({ id: "t1", at: Date.now(), events: true }));
  const answers = (choose: ReturnType<typeof setup>["choose"], refused: boolean, account = true) =>
    choose.mockImplementation(async () => ({ refused, account }));
  const sent = (update: ReturnType<typeof setup>["update"]) => update.mock.calls.map((c) => c[1]);

  it("переход не несёт копию отказа", async () => {
    const { ads, open } = setup({ events: true });
    copy();
    await ads.open({ ttclid: "x" });
    expect(open.mock.calls[0]?.[0].refused).toBeUndefined();
  });

  it("разрешили на другом устройстве: вход привязывает переход без отказа и отправляет открытый товар", async () => {
    const { ads, update, choose } = setup({ events: true });
    copy();
    answers(choose, false);
    ads.view("p1");
    void ads.open({ ttclid: "x" });
    ads.claim();
    await flush();
    expect(sent(update).filter((e) => e.consent !== undefined)).toEqual([]);
    expect(sent(update)).toContainEqual({ event: "VIEW", productId: "p1" });
    expect(adConsentCell.read()).toBeNull();
    expect(choose.mock.calls).toEqual([[{}]]);
  });

  it.each([
    ["разрешено", false, true, [{ checkout: true }]],
    ["отказ подтверждён", true, true, [{ checkout: true, consent: false }]],
    ["гость", false, false, []],
  ])("оформление, аккаунт отвечает: %s", async (_, refused, account, expected) => {
    const { ads, update, choose } = setup();
    visitHere();
    copy();
    answers(choose, refused, account);
    ads.checkout();
    await flush();
    expect(sent(update)).toEqual(expected);
  });

  it("аккаунт спросить не вышло: оформление не уходит", async () => {
    const { ads, update, choose } = setup();
    visitHere();
    copy();
    choose.mockRejectedValue(new Error("offline"));
    ads.checkout();
    await flush();
    expect(update).not.toHaveBeenCalled();
  });

  it("гостю вход через бота всё равно сообщается, но без отказа", async () => {
    const { ads, update } = setup();
    visitHere();
    copy();
    ads.login("l1");
    await flush();
    expect(sent(update)).toEqual([{ loginId: "l1" }]);
  });

  it("«разрешить» нажали, пока спрашивали аккаунт: старый ответ не перебивает", async () => {
    const { ads, choose } = setup();
    let done: () => void = () => {};
    choose.mockReturnValueOnce(new Promise((r) => (done = () => r({ refused: true, account: true }))));
    ads.sync();
    await flush();
    ads.consent(true);
    done();
    await flush();
    expect(adConsentCell.read()).toBe("1");
    expect(choose.mock.calls.map((c) => c[0].refused)).toEqual([undefined, false]);
  });
});
