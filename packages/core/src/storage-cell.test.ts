import { describe, expect, it, vi } from "vitest";
import { createStorage, type SafeStorage } from "./storage";
import { storageCell } from "./storage-cell";

function fakeStore(failWrites = false): SafeStorage {
  const data = new Map<string, string>();
  const base = createStorage("local");
  return {
    ...base,
    getItem: (k) => data.get(k) ?? null,
    setItem: (k, v) => {
      if (failWrites) return false;
      data.set(k, v);
      return true;
    },
    removeItem: (k) => void data.delete(k),
  };
}

describe("storageCell", () => {
  it("один ключ — одна ячейка; чтение отдаёт сырую строку", () => {
    const s = fakeStore();
    expect(storageCell(s, "a")).toBe(storageCell(s, "a"));
    expect(storageCell(s, "a").read()).toBeNull();
    storageCell(s, "a").write("1");
    expect(storageCell(s, "a").read()).toBe("1");
  });

  it("запись оповещает подписчиков этой вкладки, отписка работает", () => {
    const s = fakeStore();
    const cell = storageCell(s, "k");
    const fn = vi.fn();
    const off = cell.subscribe(fn);
    cell.write("x");
    cell.write(null);
    expect(fn).toHaveBeenCalledTimes(2);
    off();
    cell.write("y");
    expect(fn).toHaveBeenCalledTimes(2);
  });

  it("хранилище недоступно для записи: значение живёт в памяти, переключатель не залипает", () => {
    const s = fakeStore(true);
    const cell = storageCell(s, "open");
    cell.write("1");
    expect(cell.read()).toBe("1");
    cell.write("0");
    expect(cell.read()).toBe("0");
    cell.write(null);
    expect(cell.read()).toBeNull();
  });

  it("пока есть подписчик, запись из другой вкладки не меняет значение; без подписчика читается заново", () => {
    const s = fakeStore();
    s.setItem("lang", "uk");
    const cell = storageCell(s, "lang");
    const off = cell.subscribe(() => {});
    expect(cell.read()).toBe("uk");
    s.setItem("lang", "en"); // другая вкладка
    expect(cell.read()).toBe("uk");
    cell.write("ru"); // эта вкладка
    expect(cell.read()).toBe("ru");
    off();
    s.setItem("lang", "en");
    expect(cell.read()).toBe("en");
  });

  it("снимок стабилен: два чтения подряд дают одну и ту же строку", () => {
    const s = fakeStore();
    const cell = storageCell(s, "stable");
    cell.write(JSON.stringify({ a: 1 }));
    expect(cell.read()).toBe(cell.read());
  });
});
