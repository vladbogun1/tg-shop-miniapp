/** The letters the fake mail server (lib/fake-smtp.mjs) took from the shop. */
import { expect } from "@playwright/test";
import { FAKE_SMTP_URL } from "../env.js";

async function taken(address: string): Promise<{ text: string; via: "smtp" | "resend" | "brevo" }[]> {
  const res = await fetch(`${FAKE_SMTP_URL}/__e2e/letters?to=${encodeURIComponent(address)}`);
  return await res.json();
}

const lettersTo = async (address: string) => (await taken(address)).map((l) => l.text);

/** How many letters to this address contain the text. */
export async function lettersWith(address: string, text: string): Promise<number> {
  return (await lettersTo(address)).filter((l) => l.includes(text)).length;
}

/** How many letters to this address came each way. */
export async function lettersVia(address: string, via: "smtp" | "resend" | "brevo"): Promise<number> {
  return (await taken(address)).filter((l) => l.via === via).length;
}

/** Resend's stand-in: is its daily limit used up? */
export async function resendQuota(state: "on" | "off"): Promise<void> {
  await fetch(`${FAKE_SMTP_URL}/__e2e/resend?quota=${state}`, { method: "POST" });
}

/** Brevo's stand-in: is its limit used up? */
export async function brevoQuota(state: "on" | "off"): Promise<void> {
  await fetch(`${FAKE_SMTP_URL}/__e2e/brevo?quota=${state}`, { method: "POST" });
}

/** Letters Resend's stand-in says have been sent today. */
export async function resendUsed(used: number): Promise<void> {
  await fetch(`${FAKE_SMTP_URL}/__e2e/resend?used=${used}`, { method: "POST" });
}

/** Waits for a letter with this text (the backend sends the queue every 10 seconds) and returns the whole letter. */
export async function letterTo(address: string, containing: string | RegExp): Promise<string> {
  const matches = (text: string) => (typeof containing === "string" ? text.includes(containing) : containing.test(text));
  let found: string | undefined;
  await expect
    .poll(async () => (found = (await lettersTo(address)).find(matches)) !== undefined, {
      message: `letter to ${address} with ${containing}`,
      timeout: 60_000,
    })
    .toBe(true);
  return found!;
}
