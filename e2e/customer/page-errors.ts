/** Uncaught errors of a website page, without the noise WebKit makes when a page is left. */
import type { Page } from "@playwright/test";
import { SITE_URL } from "../env.js";

/**
 * WebKit reports a background request (a Next prefetch, /api) cut off by leaving the page as an uncaught
 * «…/localhost:3107/catalog?_rsc=… due to access control checks.». To the site's own address it cannot be a real
 * CORS failure. The same words about another host are kept: that would be one.
 */
export function isAbortedOwnRequest(message: string): boolean {
  return message.endsWith("due to access control checks.") && message.includes(`/${new URL(SITE_URL).host}/`);
}

/** Fills up while the page lives; call before the first `goto`. */
export function collectPageErrors(page: Page): string[] {
  const errors: string[] = [];
  page.on("pageerror", (e) => {
    if (!isAbortedOwnRequest(e.message)) errors.push(e.message);
  });
  return errors;
}
