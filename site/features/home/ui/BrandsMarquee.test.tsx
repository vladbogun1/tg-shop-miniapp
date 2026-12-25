import { renderToStaticMarkup } from "react-dom/server";
import { describe, expect, it } from "vitest";
import type { CatalogBrand } from "@shop/core/catalog";
import { I18nProvider } from "@/i18n/context";
import { BrandsMarquee } from "./BrandsMarquee";

const brand = (name: string) => ({ id: name, slug: name, name, productCount: 1 }) as CatalogBrand;

describe("BrandsMarquee", () => {
  // Any order of its own would be computed twice, on the server and in the browser, and could differ (React #418).
  it.each([
    [["Astrea", "без бренда", "Huano"]],
    [["без бренда", "Huano", "Astrea"]],
  ])("draws the brands in the order it was given: %j", (order) => {
    const html = renderToStaticMarkup(
      <I18nProvider locale="uk">
        <BrandsMarquee brands={order.map(brand)} />
      </I18nProvider>
    );
    const drawn = [...html.matchAll(/class="bm-word">([^<]+)</g)].map((m) => m[1]);
    expect(drawn.slice(0, order.length)).toEqual(order);
  });
});
