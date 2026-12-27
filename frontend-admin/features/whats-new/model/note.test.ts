import { describe, expect, it } from "vitest";
import { bannerText, groupItems, noteAreas, type ReleaseItem, type ReleaseNote } from "./note";

const item = (title: string, kind: ReleaseItem["kind"], areas: ReleaseItem["areas"]): ReleaseItem => ({ title, kind, areas, text: "t" });

describe("release note", () => {
  const items = [
    item("тесты", "NEW", ["INTERNAL"]),
    item("ошибка", "FIXED", ["SITE", "MINI_APP"]),
    item("кнопка", "NEW", ["ADMIN", "SITE"]),
  ];

  it("groups by kind, skips empty groups, puts internal work last", () => {
    expect(groupItems(items).map((g) => [g.title, g.items.map((i) => i.title)])).toEqual([
      ["Новое", ["кнопка", "тесты"]],
      ["Исправлено", ["ошибка"]],
    ]);
  });

  it("lists each touched area once", () => {
    expect(noteAreas({ items } as ReleaseNote)).toEqual(["ADMIN", "SITE", "MINI_APP", "INTERNAL"]);
  });

  it("banner tells how many more were missed", () => {
    expect(bannerText(1, "Самовывоз")).toBe("Самовывоз");
    expect(bannerText(3, "Самовывоз")).toBe("Самовывоз. Ещё обновлений: 2");
  });
});
