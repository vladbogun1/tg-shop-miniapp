import { describe, expect, it } from "vitest";
import { bpOf, percentOf } from "./format";

describe("наценка Розетки", () => {
  it("проценты ↔ базисные пункты", () => {
    expect(percentOf(1000)).toBe("10");
    expect(percentOf(1050)).toBe("10.5");
    expect(bpOf("10")).toBe(1000);
    expect(bpOf(" 10,5 ")).toBe(1050);
    expect(bpOf("0")).toBe(0);
  });

  it("мусор и выход за 0…100 % — null", () => {
    expect(bpOf("")).toBeNull();
    expect(bpOf("-1")).toBeNull();
    expect(bpOf("abc")).toBeNull();
    expect(bpOf("100.01")).toBeNull();
    expect(bpOf("10.555")).toBeNull();
  });

  it("комиссия ограничена своим пределом", () => {
    expect(bpOf("10,8", 50)).toBe(1080);
    expect(bpOf("50.01", 50)).toBeNull();
  });
});
