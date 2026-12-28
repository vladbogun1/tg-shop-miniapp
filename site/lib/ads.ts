"use client";

/** Реклама на сайте: движок — `@shop/customer/ads`, здесь — откуда берётся метка (адрес страницы или cookie от proxy). */
import { keepingAccount } from "@shop/customer/ads/api";
import { readAdParams, withoutAdParams } from "@shop/customer/ads/params";
import { createAdTracker } from "@shop/customer/ads/tracker";
import { AD_COOKIE } from "@/lib/ad-cookie";
import { api, refreshSession } from "@/lib/api";

/** Cookie, которую backend ставит и снимает вместе со входом. */
const SIGNED_IN = /(?:^|;\s*)signed_in=1(?:;|$)/;

export const ads = createAdTracker(keepingAccount(api.ads, () => SIGNED_IN.test(document.cookie), refreshSession));

/** Метка, пережившая перенаправление страницы (proxy.ts); cookie одноразовая. */
function takeCookie(): string {
  const raw = new RegExp(`(?:^|;\\s*)${AD_COOKIE}=([^;]*)`).exec(document.cookie)?.[1];
  if (!raw) return "";
  document.cookie = `${AD_COOKIE}=; path=/; max-age=0`;
  try {
    return decodeURIComponent(raw);
  } catch {
    return "";
  }
}

/** Один раз при открытии сайта: человек пришёл с рекламы? */
export function captureAd(): void {
  ads.resume();
  const { search, pathname, hash } = window.location;
  const fallback = takeCookie();
  const params = readAdParams(search) ?? readAdParams(fallback);
  if (!params) return;
  void ads.open({ code: params.code ?? undefined, ttclid: params.ttclid ?? undefined, source: params.source ?? undefined, path: pathname });
  const clean = withoutAdParams(search);
  if (clean !== search) window.history.replaceState(window.history.state, "", pathname + clean + hash);
}
