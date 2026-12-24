import { readFileSync } from "node:fs";
import { describe, expect, it } from "vitest";

const read = (file: string) => readFileSync(new URL(file, import.meta.url), "utf8");

describe("html { scroll-behavior: smooth }", () => {
  // Next 16 scrolls a new page to the top by itself; with smooth scrolling on <html> that glides for ~0.7 s
  // unless the root element says data-scroll-behavior="smooth" (Next then switches it off for the jump only).
  it("the root layout tells Next about it", () => {
    expect(read("./globals.css")).toMatch(/html\s*\{[^}]*scroll-behavior:\s*smooth/);
    expect(read("./[locale]/layout.tsx")).toMatch(/<html[^>]*data-scroll-behavior="smooth"/);
  });
});
