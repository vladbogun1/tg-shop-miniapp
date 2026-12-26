// @vitest-environment jsdom
import { describe, expect, it } from "vitest";
import { act, renderHook } from "@shop/ui/test-hook";
import type { DeliveryKey } from "../delivery/contract";
import { useChosenPayment } from "./payment-choice";

const full = { id: "full", requiresPrepayment: false };
const prepay = { id: "pre", requiresPrepayment: true, prepaymentMinor: 20000 };
const cash = { id: "cash", requiresPrepayment: false, kind: "ON_DELIVERY", deliveryMethods: ["PICKUP"] };
const npPrepay = { ...prepay, deliveryMethods: ["WAREHOUSE", "POSTOMAT", "DOORS"] };

describe("useChosenPayment (характеризация: выбор закрепляется, а смена выбора сама — «switched»)", () => {
  it("пока варианты не загружены, ничего не выбрано и switched = false", () => {
    const h = renderHook(() => useChosenPayment(undefined, 50000));
    expect(h.result.current.chosen).toBeNull();
    expect(h.result.current.switched).toBe(false);
  });

  it("выбранный вариант остаётся, switched = false", () => {
    const h = renderHook(() => useChosenPayment([full, prepay], 50000));
    act(() => h.result.current.choose("pre"));
    expect(h.result.current.chosenId).toBe("pre");
    expect(h.result.current.dueNow).toBe(20000);
    expect(h.result.current.switched).toBe(false);
  });

  it("выбранный вариант пропал (другая доставка/сумма): подставляется полная оплата и switched = true", () => {
    let loaded = [full, prepay];
    const h = renderHook(() => useChosenPayment(loaded, 50000));
    act(() => h.result.current.choose("pre"));
    loaded = [full];
    h.rerender();
    expect(h.result.current.chosenId).toBe("full");
    expect(h.result.current.switched).toBe(true);
    // закрепилось в состоянии: вернулся прежний список — выбор не «прыгает» обратно
    loaded = [full, prepay];
    h.rerender();
    expect(h.result.current.chosenId).toBe("full");
  });

  it("выбрал заново — switched сбрасывается", () => {
    let loaded = [full, prepay];
    const h = renderHook(() => useChosenPayment(loaded, 50000));
    act(() => h.result.current.choose("pre"));
    loaded = [full];
    h.rerender();
    expect(h.result.current.switched).toBe(true);
    act(() => h.result.current.choose("full"));
    expect(h.result.current.switched).toBe(false);
  });

  it("остались только предоплатные, выбранного нет: выбор обнуляется, switched = true", () => {
    let loaded = [full, prepay];
    const h = renderHook(() => useChosenPayment(loaded, 50000));
    act(() => h.result.current.choose("full"));
    loaded = [prepay];
    h.rerender();
    expect(h.result.current.chosen).toBeNull();
    expect(h.result.current.switched).toBe(true);
  });
});

describe("useChosenPayment: самовывоз — наличные подставлены сразу", () => {
  const setup = (onlineOnly = false) => {
    let tab: DeliveryKey = "WAREHOUSE";
    const h = renderHook(() => useChosenPayment([cash, npPrepay, full], 50000, onlineOnly, tab));
    const go = (next: DeliveryKey) => {
      tab = next;
      h.rerender();
      return h.result.current;
    };
    return { h, go };
  };

  it("ничего не выбирал: на НП пусто, при самовывозе наличные, обратно на НП снова пусто и без «switched»", () => {
    const { h, go } = setup();
    expect(h.result.current.options.map((o) => o.id)).toEqual(["pre", "full"]);
    expect(h.result.current.chosenId).toBeNull();
    const pickup = go("PICKUP");
    expect(pickup.options.map((o) => o.id)).toEqual(["cash", "full"]);
    expect(pickup.chosenId).toBe("cash");
    expect(pickup.dueNow).toBe(0);
    expect(pickup.payOnDelivery).toBe(50000);
    expect(pickup.switched).toBe(false);
    const back = go("WAREHOUSE");
    expect(back.chosenId).toBeNull();
    expect(back.switched).toBe(false);
  });

  it("предоплата НП при самовывозе недоступна: наличные и «switched», вернулся — снова предоплата", () => {
    const { h, go } = setup();
    act(() => h.result.current.choose("pre"));
    const pickup = go("PICKUP");
    expect(pickup.chosenId).toBe("cash");
    expect(pickup.switched).toBe(true);
    const back = go("WAREHOUSE");
    expect(back.chosenId).toBe("pre");
    expect(back.switched).toBe(false);
  });

  it("полную оплату, выбранную самим, наличные не перебивают", () => {
    const { h, go } = setup();
    act(() => h.result.current.choose("full"));
    expect(go("PICKUP").chosenId).toBe("full");
  });

  it("покупателю «только онлайн» наличных нет", () => {
    const { go } = setup(true);
    const pickup = go("PICKUP");
    expect(pickup.options.map((o) => o.id)).toEqual(["full"]);
    expect(pickup.chosenId).toBeNull();
  });
});
