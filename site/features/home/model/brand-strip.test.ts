import { describe, expect, it } from "vitest";
import type { CatalogBrand } from "@shop/core/catalog";
import { brandStrip } from "./brand-strip";

const brand = (name: string, productCount: number) => ({ id: name, slug: name, name, productCount }) as CatalogBrand;
const names = (list: CatalogBrand[]) => list.map((b) => b.name);

describe("brandStrip", () => {
  it("drops brands without products and puts the biggest first", () => {
    expect(names(brandStrip([brand("A", 1), brand("B", 0), brand("C", 5)], "uk"))).toEqual(["C", "A"]);
  });

  it("orders equal counts by the page's language, not by the machine's", () => {
    const list = [brand("Astrea", 1), brand("без бренда", 1), brand("Huano", 1)];
    expect(names(brandStrip(list, "uk"))).toEqual(["без бренда", "Astrea", "Huano"]);
    expect(names(brandStrip(list, "ru"))).toEqual(["без бренда", "Astrea", "Huano"]);
    expect(names(brandStrip(list, "en"))).toEqual(["Astrea", "Huano", "без бренда"]);
  });
});
