import { describe, expect, it } from "vitest";
import { allReady, patchDraft, readyIds, REVIEW_MAX_PHOTOS, roomFor, type DraftPhoto } from "./draft-photos";
import { fitInto } from "./photo-file";

const item = (id: string, photoId?: number): DraftPhoto => ({
  id,
  file: new File(["x"], `${id}.jpg`),
  preview: null,
  status: photoId ? "ready" : "uploading",
  progress: photoId ? 1 : 0,
  photo: photoId ? { id: photoId, key: `k${photoId}` } : null,
});

describe("фото черновика отзыва", () => {
  it("место считается вместе с уже прикреплёнными и не уходит в минус", () => {
    expect(roomFor([], 0)).toBe(REVIEW_MAX_PHOTOS);
    expect(roomFor([item("a")], 3)).toBe(1);
    expect(roomFor([item("a"), item("b")], 5)).toBe(0);
  });
  it("id идут в порядке показа, а не в порядке ответов сервера", () => {
    let list = [item("a"), item("b")];
    list = patchDraft(list, "b", { status: "ready", photo: { id: 2, key: "k2" } });
    expect(allReady(list)).toBe(false);
    list = patchDraft(list, "a", { status: "ready", photo: { id: 9, key: "k9" } });
    expect(readyIds(list)).toEqual([9, 2]);
    expect(allReady(list)).toBe(true);
  });
  it("поздний ответ по убранному фото ничего не меняет", () => {
    const list = [item("a", 1)];
    expect(patchDraft(list, "gone", { status: "failed" })).toEqual(list);
  });
  it("незагрузившееся фото держит отправку", () => {
    expect(allReady([item("a", 1), { ...item("b"), status: "failed" }])).toBe(false);
  });
});

describe("размер фото перед отправкой", () => {
  it("вписывает по большей стороне и не увеличивает маленькое", () => {
    expect(fitInto(4000, 3000, 2048)).toEqual({ width: 2048, height: 1536 });
    expect(fitInto(3000, 4000, 2048)).toEqual({ width: 1536, height: 2048 });
    expect(fitInto(800, 600, 2048)).toEqual({ width: 800, height: 600 });
  });
});
