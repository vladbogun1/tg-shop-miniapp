import { describe, expect, it } from "vitest";
import { formerSuppliesHref } from "./former";

describe("старые адреса поставок", () => {
  it.each([
    [{}, "/supplies"],
    [{ tab: "drafts" }, "/supplies?task=WAITING"],
    [{ tab: "demand" }, "/supplies?view=demand"],
    [{ tab: "constructor" }, "/supplies"],
    [{ tab: "demand", newProduct: "a-b" }, "/supplies/new?product=a-b"],
    [{ newProduct: ["x&y", "z"] }, "/supplies/new?product=x%26y"],
  ])("%o → %s", (params, href) => {
    expect(formerSuppliesHref(params)).toBe(href);
  });
});
