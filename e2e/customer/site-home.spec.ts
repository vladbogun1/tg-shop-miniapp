/** Website home page: what the browser renders first must be the server HTML, or React throws the page away (#418). */
import { expect, test } from "./fixtures.js";
import { collectPageErrors } from "./page-errors.js";
import { SITE_URL } from "../env.js";

// Different browser languages on purpose: whatever language the server machine has, one of these sorts
// Latin and Cyrillic names the other way round.
for (const { path, locale } of [
  { path: "/", locale: "uk-UA" },
  { path: "/ru", locale: "ru-RU" },
  { path: "/en", locale: "en-US" },
]) {
  test.describe(`головна ${path}, браузер ${locale}`, () => {
    test.use({ baseURL: SITE_URL, locale });

    test("гідрація без помилок, бренди латиницею й кирилицею на місці", async ({ page }) => {
      const errors = collectPageErrors(page);

      // The stack opens the site before the seed is in, so the first copy in the 60 s page cache may have no brands.
      // The strip writes its speed onto the track right after hydration.
      await expect(async () => {
        await page.goto(path);
        await expect(page.locator(".bm-track")).toHaveAttribute("style", /--bm-dur/, { timeout: 5_000 });
      }).toPass({ timeout: 75_000 });
      await expect(page.locator(".bm-item", { hasText: "Astrea" }).first()).toBeAttached();
      await expect(page.locator(".bm-item", { hasText: "без бренда" }).first()).toBeAttached();
      expect(errors).toEqual([]);
    });
  });
}
