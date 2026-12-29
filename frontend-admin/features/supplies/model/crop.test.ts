import { expect, it } from "vitest";
import { cropOf, markOf } from "./crop";
import { cleanValue } from "./value";
import type { SupplyPlace } from "./types";

const place = (left: number, top: number, right: number, bottom: number): SupplyPlace => ({ documentId: "1", fileId: "2", left, top, right, bottom });

it("на скрине телефона видна вся ширина и соседние строки: рамка модели неточная", () => {
  const c = cropOf(place(3000, 5000, 5940, 5200), { width: 1000, height: 2000 });
  expect(c?.width).toBeCloseTo(100);
  expect(c?.left).toBeCloseTo(0);
  expect(c?.ratio).toBeCloseTo(1 / 0.42);
  // высокая строка показывается целиком
  expect(cropOf(place(0, 2060, 10_000, 5940), { width: 1000, height: 2000 })?.ratio).toBeCloseTo(1000 / 800);
});

it("в таблице на весь экран виден только кусок строки: иначе не прочитать", () => {
  const c = cropOf(place(1060, 5060, 5940, 5940), { width: 2000, height: 1000 });
  // 50 % ширины × 2000 против 10 % высоты × 1000
  expect(c?.ratio).toBeCloseTo(1000 / 100);
  expect(c?.width).toBeCloseTo(200);
  expect(c?.left).toBeCloseTo(-20);
  expect(c?.top).toBeCloseTo(-500);
});

it("за край скрина не выходит, пустое место не показывает", () => {
  expect(cropOf(place(0, 0, 10_000, 10_000), { width: 10, height: 10 })).toEqual({ ratio: 1, width: 100, left: -0, top: -0 });
  expect(cropOf(place(5, 5, 5, 9), { width: 10, height: 10 })).toBeNull();
  expect(markOf(place(1000, 2000, 3000, 2500))).toEqual({ left: 10, top: 20, width: 20, height: 5 });
});

it("число приводится к виду, в котором его хранит сервер", () => {
  expect(cleanValue("money", " 1 234,5 ")).toBe("1234.50");
  expect(cleanValue("money", "0")).toBe("0.00");
  expect(cleanValue("money", "12.345")).toBeNull();
  expect(cleanValue("count", "3")).toBe("3");
  expect(cleanValue("count", "0")).toBeNull();
  expect(cleanValue("count", "2,5")).toBeNull();
  expect(cleanValue("rate", "6,1500")).toBe("6.1500");
  expect(cleanValue("rate", "0")).toBeNull();
  expect(cleanValue("text", "  a  ")).toBe("a");
  expect(cleanValue("money", "")).toBe("");
});
