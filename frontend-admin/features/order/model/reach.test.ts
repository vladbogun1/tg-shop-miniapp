import { describe, expect, it } from "vitest";
import { reachOf } from "./reach";

describe("reachOf", () => {
  it("гостю пишем письмом, остальным — в бот, без Telegram id — никак", () => {
    expect(reachOf({ admin: { guest: true }, tgUserId: 0 })).toBe("mail");
    expect(reachOf({ admin: { guest: false }, tgUserId: 42 })).toBe("telegram");
    expect(reachOf({ admin: null, tgUserId: null })).toBe("none");
  });
});
