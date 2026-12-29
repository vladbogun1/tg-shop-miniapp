/**
 * Website home and catalog hydrate without React errors (#418 «Hydration failed…») — repeated, because the cause
 * (a second client-side sort, a streamed element replayed) depends on timing and on the browser's collation.
 * Runs in both projects: Chromium (desktop) and WebKit (iPhone).
 */
import { expect, test } from "./fixtures.js";
import { collectPageErrors } from "./page-errors.js";
import { SITE_URL } from "../env.js";

const LOADS = 10;

for (const { prefix, locale } of [
  { prefix: "", locale: "uk-UA" },
  { prefix: "/ru", locale: "ru-RU" },
  { prefix: "/en", locale: "en-US" },
]) {
  for (const page of ["", "/catalog"]) {
    test.describe(`гідрація ${prefix}${page || "/"} (${locale})`, () => {
      test.use({ baseURL: SITE_URL, locale });

      test(`${LOADS} завантажень без помилок React`, async ({ page: p }) => {
        test.setTimeout(180_000);
        const errors = collectPageErrors(p);
        p.on("console", (m) => {
          if (m.type() === "error" && /hydrat|#418|#423|#425/i.test(m.text())) errors.push(m.text());
        });
        for (let i = 0; i < LOADS; i++) {
          await p.goto(`${prefix}${page}` || "/", { waitUntil: "networkidle" });
        }
        expect(errors).toEqual([]);
      });
    });
  }
}
