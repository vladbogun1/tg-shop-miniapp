// @vitest-environment jsdom
import { renderToString } from "react-dom/server";
import { createElement } from "react";
import { describe, expect, it } from "vitest";
import { createStorage } from "@shop/core/storage";
import { storageCell } from "@shop/core/storage-cell";
import { act, renderHook } from "./test-hook";
import { useStoredCell } from "./use-stored-cell";

describe("useStoredCell", () => {
  it("читает записанное значение, обновляется при записи через ячейку", () => {
    const store = createStorage("local", "t1:");
    store.setItem("open", "1");
    const cell = storageCell(store, "open");
    const h = renderHook(() => useStoredCell(cell));
    expect(h.result.current).toBe("1");
    act(() => cell.write("0"));
    expect(h.result.current).toBe("0");
  });

  it("сервер (renderToString) видит fallback, а не хранилище — гидрация не расходится", () => {
    const store = createStorage("local", "t2:");
    store.setItem("open", "1");
    const cell = storageCell(store, "open");
    function Probe() {
      return createElement("span", null, String(useStoredCell(cell, "default")));
    }
    expect(renderToString(createElement(Probe))).toContain("default");
  });

  it("хранилище заблокировано: переключатель продолжает работать из памяти", () => {
    const blocked = {
      getItem: () => null,
      setItem: () => false,
      removeItem: () => {},
      getJson: () => null,
      setJson: () => false,
    };
    const cell = storageCell(blocked, "k");
    const h = renderHook(() => useStoredCell(cell));
    expect(h.result.current).toBeNull();
    act(() => cell.write("1"));
    expect(h.result.current).toBe("1");
  });
});
