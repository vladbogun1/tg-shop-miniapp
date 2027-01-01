// @vitest-environment jsdom
import { act } from "react";
import { createRoot } from "react-dom/client";
import { beforeEach, expect, it, vi } from "vitest";
import { OptionRow } from "./FacetPanel";

const setDraft = vi.hoisted(() => vi.fn());
vi.mock("./CatalogNav", () => ({ useNav: () => ({ setDraft }), rangeToken: () => "" }));

const next = { attrs: { color: ["black"] } };

async function row(count: number) {
  const box = document.createElement("div");
  await act(async () => createRoot(box).render(<OptionRow next={next} selected={false} changed={false} label="Black" count={count} />));
  return box;
}

beforeEach(() => {
  vi.stubGlobal("IS_REACT_ACT_ENVIRONMENT", true);
  setDraft.mockClear();
});

it("a filter option gives a crawler no link to follow and still toggles", async () => {
  const box = await row(23);
  expect(box.querySelector("a")).toBeNull();
  box.querySelector<HTMLElement>("[role=checkbox]")!.click();
  expect(setDraft).toHaveBeenCalledWith(next, expect.anything());
});

it("an option with no products does nothing", async () => {
  const box = await row(0);
  box.querySelector<HTMLElement>("[role=checkbox]")!.click();
  expect(setDraft).not.toHaveBeenCalled();
});
