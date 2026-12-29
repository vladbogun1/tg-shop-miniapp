import { describe, expect, it } from "vitest";
import { demandOfProduct, peopleOfRows, releaseSummary, sumReleases } from "./demand";
import type { Demand } from "./types";

const row = (over: Partial<Demand>): Demand => ({ productId: "p1", variantId: null, people: 0, units: 0, productPeople: null, ...over }) as Demand;

describe("«Чего ждут»", () => {
  it("люди по товару не считаются дважды по вариантам", () => {
    const rows = [row({ people: 3, units: 3, productPeople: 4 }), row({ variantId: "v", people: 2, units: 2, productPeople: 4 })];
    expect(peopleOfRows(rows)).toBe(4);
    expect(peopleOfRows([row({ people: 3 }), row({ people: 2 })])).toBe(5);
    expect(demandOfProduct(rows, "p1")).toEqual({ people: 4, units: 5 });
    expect(demandOfProduct(rows, "other")).toBeNull();
    expect(demandOfProduct(undefined, "p1")).toBeNull();
  });

  it("раздача броней: суммирование и сообщение", () => {
    const sum = sumReleases([
      { heldPeople: 2, heldQty: 3, shortPeople: 1, freeAfter: 0 },
      { heldPeople: 1, heldQty: 1, shortPeople: 0, freeAfter: 4 },
    ]);
    expect(sum).toEqual({ heldPeople: 3, heldQty: 4, shortPeople: 1, freeAfter: 4 });
    expect(releaseSummary(sum)).toBe("Бронь получили 3 чел (4 шт), не хватило 1 чел");
    expect(releaseSummary(sumReleases([]))).toBe("Бронь никому не ушла: свободных штук нет");
  });
});
