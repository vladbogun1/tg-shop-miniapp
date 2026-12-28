/** The letters the fake mail server (lib/fake-smtp.mjs) took from the shop. */
import { expect } from "@playwright/test";
import { FAKE_SMTP_URL } from "../env.js";

async function lettersTo(address: string): Promise<string[]> {
  const res = await fetch(`${FAKE_SMTP_URL}/__e2e/letters?to=${encodeURIComponent(address)}`);
  return ((await res.json()) as { text: string }[]).map((l) => l.text);
}

/** Waits for a letter with this text (the backend sends the queue every 10 seconds) and returns the whole letter. */
export async function letterTo(address: string, containing: string | RegExp): Promise<string> {
  const matches = (text: string) => (typeof containing === "string" ? text.includes(containing) : containing.test(text));
  let found: string | undefined;
  await expect
    .poll(async () => (found = (await lettersTo(address)).find(matches)) !== undefined, {
      message: `letter to ${address} with ${containing}`,
      timeout: 45_000,
    })
    .toBe(true);
  return found!;
}
