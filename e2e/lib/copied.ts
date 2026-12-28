/** Что страница положила в буфер: настоящий буфер WebKit тесту не отдаёт, поэтому запись перехватываем. */
import type { BrowserContext, Page } from "@playwright/test";

type Probe = { __copied?: string[] };

export async function watchClipboard(context: BrowserContext): Promise<void> {
  await context.addInitScript(() => {
    const w = window as unknown as Probe;
    w.__copied = [];
    Object.defineProperty(navigator, "clipboard", {
      configurable: true,
      value: { writeText: (s: string) => (w.__copied!.push(s), Promise.resolve()) },
    });
  });
}

export const copied = (page: Page): Promise<string[]> => page.evaluate(() => (window as unknown as Probe).__copied ?? []);
