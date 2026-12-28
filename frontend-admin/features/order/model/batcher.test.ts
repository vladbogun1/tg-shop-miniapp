import { describe, expect, it, vi } from "vitest";
import { createBatcher } from "./batcher";

describe("createBatcher", () => {
  it("один запрос на пачку, повтор id не удваивается, нет ответа — null", async () => {
    const load = vi.fn(async (ids: string[]) => ids.filter((i) => i !== "c").map((id) => ({ id })));
    const get = createBatcher(load, (v) => v.id, 2);
    expect(await Promise.all([get("a"), get("a"), get("b"), get("c")])).toEqual([{ id: "a" }, { id: "a" }, { id: "b" }, null]);
    expect(load.mock.calls.map(([ids]) => ids)).toEqual([["a", "b"], ["c"]]);
  });
  it("сбой одной пачки не ломает следующую", async () => {
    const load = vi.fn(async (ids: string[]) => ids.map((id) => ({ id })));
    load.mockRejectedValueOnce(new Error("x"));
    const get = createBatcher(load, (v) => v.id, 10);
    await expect(get("a")).rejects.toThrow("x");
    expect(await get("a")).toEqual({ id: "a" });
  });
});
