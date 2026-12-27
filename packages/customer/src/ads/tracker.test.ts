import { beforeEach, describe, expect, it, vi } from "vitest";
import type { AdOpened, AdsApi } from "./api";
import { adParamsQuery, readAdParams, withoutAdParams } from "./params";
import { adConsentCell, adVisitCell, asksConsent, createAdTracker } from "./tracker";

const opened = (p: Partial<AdOpened> = {}): AdOpened => ({ touchId: "t1", askConsent: false, target: "HOME", targetId: null, ...p });
const flush = () => new Promise((r) => setTimeout(r, 0));

function setup(res: Partial<AdOpened> = {}) {
  const open = vi.fn<AdsApi["open"]>(async () => opened(res));
  const update = vi.fn<AdsApi["update"]>(async () => undefined);
  return { open, update, ads: createAdTracker({ open, update }) };
}
const asks = () => asksConsent(adVisitCell.read(), adConsentCell.read());

beforeEach(() => {
  adVisitCell.write(null);
  adConsentCell.write(null);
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
    expect(asks()).toBe(false);
  });
});

describe("согласие", () => {
  it("до ответа просмотры и корзина не уходят; «Разрешить» отправляет согласие, затем открытый товар", async () => {
    const { ads, update } = setup({ askConsent: true });
    await ads.open({ ttclid: "x" });
    expect(asks()).toBe(true);
    ads.view("p1");
    ads.cart("p1");
    await flush();
    expect(update).not.toHaveBeenCalled();
    ads.consent(true);
    await flush();
    expect(asks()).toBe(false);
    ads.cart("p1");
    await flush();
    expect(update.mock.calls.map((c) => c[1])).toEqual([{ consent: true }, { event: "VIEW", productId: "p1" }, { event: "CART", productId: "p1" }]);
  });

  it("«Отклонить» действует и для следующего перехода: не спрашиваем и не шлём", async () => {
    const { ads, open, update } = setup({ askConsent: true });
    await ads.open({ ttclid: "x" });
    ads.consent(false);
    open.mockResolvedValueOnce(opened({ touchId: "t2", askConsent: true }));
    await ads.open({ ttclid: "y" });
    ads.view("p1");
    await flush();
    expect(asks()).toBe(false);
    expect(update.mock.calls).toEqual([["t1", { consent: false }], ["t2", { consent: false }]]);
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
