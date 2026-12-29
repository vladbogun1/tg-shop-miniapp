import { describe, expect, it } from "vitest";
import { addPhoto, lacks, MAX_PHOTOS, photosOf, preparing, specsOf } from "./card";

describe("карточка нового товара", () => {
  it("берёт только ссылку, один раз и не больше предела", () => {
    expect(addPhoto([], " https://a.example/1.png ")).toEqual(["https://a.example/1.png"]);
    expect(addPhoto([], "a.example/1.png")).toMatch(/https/);
    expect(addPhoto(["https://a.example/1.png"], "https://a.example/1.png")).toMatch(/уже/);
    const full = Array.from({ length: MAX_PHOTOS }, (_, i) => `https://a.example/${i}.png`);
    expect(addPhoto(full, "https://a.example/new.png")).toMatch(/Не больше/);
  });

  it("читает список фото и характеристики, не падая на испорченных", () => {
    expect(photosOf("")).toEqual([]);
    expect(photosOf("a\nb")).toEqual(["a", "b"]);
    expect(specsOf("{")).toEqual({});
    expect(specsOf("[1]")).toEqual({});
    expect(specsOf('{"dpi":26000}')).toEqual({ dpi: 26000 });
  });

  it("цену не требует: её спросят при приёмке", () => {
    expect(lacks({ missing: ["CARD_PRICE"] })).toEqual([]);
    expect(lacks({ missing: ["CARD_PRICE", "CARD_PHOTOS"] })).toEqual(["CARD_PHOTOS"]);
  });

  it("очередь к ИИ — тоже работа", () => {
    expect(preparing({ state: "WAITING" })).toBe(true);
    expect(preparing({ state: "WORKING" })).toBe(true);
    expect(preparing({ state: "FAILED" })).toBe(false);
    expect(preparing({ state: null })).toBe(false);
  });
});
