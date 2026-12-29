import { describe, expect, it } from "vitest";
import { guestTabs, overGuestLimit } from "./guest-rules";

const offer = { enabled: true, payWithinMinutes: 60, maxPerProduct: 2, maxUnits: 5 };
const line = (productId: string, quantity: number, variantId?: string) => ({ productId, variantId, quantity });

describe("ordering without signing in", () => {
  it("leaves only the branch and the parcel locker", () => {
    expect(guestTabs(["WAREHOUSE", "POSTOMAT", "DOORS", "PICKUP"])).toEqual(["WAREHOUSE", "POSTOMAT"]);
  });

  it("counts each size of a product on its own", () => {
    expect(overGuestLimit([line("a", 2), line("b", 2), line("c", 1)], offer)).toBe(false);
    expect(overGuestLimit([line("a", 1), line("a", 2)], offer)).toBe(true);
    expect(overGuestLimit([line("a", 2, "s"), line("a", 2, "m")], offer)).toBe(false);
    expect(overGuestLimit([line("a", 2), line("b", 2), line("c", 2)], offer)).toBe(true);
  });
});
