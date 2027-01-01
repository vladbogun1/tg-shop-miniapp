import { afterEach, expect, it, vi } from "vitest";
import robots from "./robots";

afterEach(() => vi.unstubAllEnvs());

it("closes filter combinations to crawlers and keeps the rest of the catalog open", () => {
  vi.stubEnv("SITE_INDEXABLE", "true");
  const [rule] = [robots().rules].flat();
  expect(rule.disallow).toEqual(expect.arrayContaining(["/*?f.", "/*&f.", "/en/account"]));
  expect(rule.disallow).not.toContain("/");
  expect(rule.allow).toBe("/");
});
