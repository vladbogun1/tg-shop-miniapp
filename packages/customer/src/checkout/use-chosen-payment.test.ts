// @vitest-environment jsdom
import { describe, expect, it } from "vitest";
import { act, renderHook } from "@shop/ui/test-hook";
import { useChosenPayment } from "./payment-choice";

const full = { id: "full", requiresPrepayment: false };
const prepay = { id: "pre", requiresPrepayment: true, prepaymentMinor: 20000 };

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
