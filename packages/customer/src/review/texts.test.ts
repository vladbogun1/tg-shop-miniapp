import { describe, expect, it } from "vitest";
import type { LooseT } from "@shop/core/i18n";
import { bonusOffersPhrase, bonusTiersTexts } from "./texts";

const t = ((key: string, p?: Record<string, unknown>) => (p ? `${key}(${Object.values(p).join("|")})` : key)) as LooseT;
const money = (minor: number) => `${minor / 100} ₴`;
const withPhoto = { percent: 5, maxDiscountMinor: 10_000 };
const withoutPhoto = { percent: 2, maxDiscountMinor: 4_000 };

describe("тексты бонуса за отзыв", () => {
  it("оба размера — одной фразой, порядок «с фото, без фото»", () => {
    const s = bonusOffersPhrase({ withPhoto, withoutPhoto }, t, money)!;
    expect(s.startsWith("reviews.offer.both(")).toBe(true);
    expect(s.indexOf("100 ₴")).toBeLessThan(s.indexOf("40 ₴"));
  });
  it("бонус только за фото, только без фото и никакого", () => {
    expect(bonusOffersPhrase({ withPhoto, withoutPhoto: null }, t, money)).toContain("reviews.offer.photoOnly");
    expect(bonusOffersPhrase({ withPhoto: null, withoutPhoto }, t, money)).toContain("reviews.offer.any");
    expect(bonusOffersPhrase({ withPhoto: null, withoutPhoto: null }, t, money)).toBeNull();
    expect(bonusOffersPhrase(undefined, t, money)).toBeNull();
    expect(bonusTiersTexts({ withPhoto: null, withoutPhoto: null }, t, money)).toBeNull();
  });

  it("сумма в скобках не рвётся между строками", () => {
    const real = ((key: string, v?: Record<string, unknown>) =>
      key === "reviews.bonus.percentCapped" ? `−${v?.n}% (до ${v?.max})` : String(v?.d ?? key)) as typeof t;
    const s = bonusOffersPhrase({ withPhoto: { percent: 5, maxDiscountMinor: 10_000 }, withoutPhoto: null }, real, money);
    expect(s).toBe("−5% (до\u00a0100\u00a0₴)");
  });
});
