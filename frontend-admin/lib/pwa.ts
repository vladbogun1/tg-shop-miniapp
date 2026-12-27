"use client";

/**
 * The admin as an installed app: service worker registration and updates, the install prompt
 * (Android/desktop Chrome) and the iOS «На экран Домой» hint, platform detection.
 *
 * State lives in a tiny module-level store (useSyncExternalStore) because the browser events that
 * feed it — `beforeinstallprompt`, a waiting worker — fire once, before any component may care.
 */
import { useSyncExternalStore } from "react";
import { localStore } from "@shop/core/storage";
import { nowMs } from "@shop/core/time";
import { parseIosVersion, type IosVersion } from "./ios-version";

/** Chrome's install prompt event (not in lib.dom). */
interface BeforeInstallPromptEvent extends Event {
  prompt: () => Promise<void>;
  userChoice: Promise<{ outcome: "accepted" | "dismissed" }>;
}

export interface PwaState {
  /** This page is older than the installed worker — offer «Обновить приложение». */
  updateReady: boolean;
  /** Chrome offered installation (Android / desktop); `promptInstall()` shows its dialog. */
  canInstall: boolean;
  /** Running as the installed app (home screen / app window). */
  standalone: boolean;
  /** Service worker controls this page. */
  controlled: boolean;
}

let state: PwaState = { updateReady: false, canInstall: false, standalone: false, controlled: false };
const listeners = new Set<() => void>();
let installEvent: BeforeInstallPromptEvent | null = null;
let registration: ServiceWorkerRegistration | null = null;
let started = false;

function set(patch: Partial<PwaState>): void {
  state = { ...state, ...patch };
  listeners.forEach((l) => l());
}

function subscribe(l: () => void): () => void {
  listeners.add(l);
  return () => listeners.delete(l);
}

const SERVER_STATE: PwaState = state;

export function usePwa(): PwaState {
  return useSyncExternalStore(subscribe, () => state, () => SERVER_STATE);
}

// ---- platform -------------------------------------------------------------------------------

export function isStandalone(): boolean {
  if (typeof window === "undefined") return false;
  return (
    window.matchMedia?.("(display-mode: standalone)").matches ||
    window.matchMedia?.("(display-mode: fullscreen)").matches ||
    (navigator as Navigator & { standalone?: boolean }).standalone === true
  );
}

/** iPhone / iPad (iPadOS reports itself as a Mac with touch). */
export function isIos(): boolean {
  if (typeof navigator === "undefined") return false;
  return /iPhone|iPad|iPod/.test(navigator.userAgent) || (navigator.platform === "MacIntel" && navigator.maxTouchPoints > 1);
}

/** Safari itself on iOS — the only browser there whose share sheet reliably has «На экран Домой». */
export function isIosSafari(): boolean {
  if (!isIos()) return false;
  const ua = navigator.userAgent;
  return /Safari\//.test(ua) && !/CriOS|FxiOS|EdgiOS|OPiOS|YaBrowser|GSA\/|Telegram/.test(ua);
}

/** iOS major.minor, or null elsewhere (Web Push needs 16.4+ and the installed app). */
export function iosVersion(): IosVersion | null {
  if (!isIos()) return null;
  return parseIosVersion(navigator.userAgent);
}

// ---- service worker -------------------------------------------------------------------------

const SW_ENABLED = process.env.NODE_ENV === "production" || process.env.NEXT_PUBLIC_SW_DEV === "1";

/** Build of this page; its worker is registered as /sw.js?v=<build>. */
const PAGE_BUILD = process.env.NEXT_PUBLIC_APP_BUILD || "dev";

/** How long «Обновить приложение» waits for the new worker before reloading anyway. */
const ACTIVATION_TIMEOUT_MS = 3000;

/** The user tapped «Обновить приложение» in this window (another window's update must not reload it). */
let updateRequested = false;
let reloading = false;

function reloadOnce(): void {
  if (reloading) return;
  reloading = true;
  window.location.reload();
}

function buildOf(worker: ServiceWorker): string | null {
  return new URL(worker.scriptURL).searchParams.get("v");
}

/**
 * A worker is installed and waiting. Usually it was registered by this very page, freshly loaded after a
 * deploy: the page is already new, so the worker takes over silently. Only a window still running an older
 * build has something to update. (Controlled by its own build already = the server's sw.js has changed under
 * this window since: the window is the old one, although the new worker carries its build in the URL.)
 */
function onWaiting(worker: ServiceWorker): void {
  const controller = navigator.serviceWorker.controller;
  if (!controller) return; // the very first install
  const pageIsNew = buildOf(worker) === PAGE_BUILD && buildOf(controller) !== PAGE_BUILD;
  if (pageIsNew) worker.postMessage({ type: "SKIP_WAITING" });
  set({ updateReady: !pageIsNew });
}

function watchWaiting(reg: ServiceWorkerRegistration): void {
  // An update that was already waiting when the page opened. While this page's own worker is still installing,
  // the waiting one is a skipped older release about to be replaced — not an update.
  if (reg.waiting && !reg.installing) onWaiting(reg.waiting);
  reg.addEventListener("updatefound", () => {
    const worker = reg.installing;
    if (!worker) return;
    worker.addEventListener("statechange", () => {
      if (worker.state === "installed") onWaiting(worker);
    });
  });
}

/** Called once from the client root. Safe to call more than once. */
export function startPwa(): void {
  if (started || typeof window === "undefined") return;
  started = true;
  set({ standalone: isStandalone() });
  window.matchMedia?.("(display-mode: standalone)").addEventListener?.("change", () => set({ standalone: isStandalone() }));

  window.addEventListener("beforeinstallprompt", (e) => {
    e.preventDefault(); // we show our own button instead of Chrome's mini-infobar
    installEvent = e as BeforeInstallPromptEvent;
    set({ canInstall: true });
  });
  window.addEventListener("appinstalled", () => {
    installEvent = null;
    set({ canInstall: false });
  });

  if (!("serviceWorker" in navigator) || !SW_ENABLED) return;
  set({ controlled: !!navigator.serviceWorker.controller });

  // Tells the worker whether this window is the installed app or a browser tab, so a tapped
  // notification opens in the app rather than in Chrome (public/sw.js, notificationclick).
  const standalone = () =>
    window.matchMedia("(display-mode: standalone)").matches ||
    (navigator as Navigator & { standalone?: boolean }).standalone === true;
  navigator.serviceWorker.addEventListener("message", (e: MessageEvent) => {
    if ((e.data as { type?: string } | null)?.type === "WHO_ARE_YOU") {
      e.ports[0]?.postMessage({ standalone: standalone() });
    }
  });
  if (standalone()) {
    void navigator.serviceWorker.ready
      .then((reg) => reg.active?.postMessage({ type: "APP_MODE", standalone: true }))
      .catch(() => undefined);
  }

  navigator.serviceWorker.addEventListener("controllerchange", () => {
    set({ controlled: true });
    // Only reload for an update the user asked for in this window.
    if (updateRequested) reloadOnce();
  });

  const register = () =>
    navigator.serviceWorker
      .register(`/sw.js?v=${encodeURIComponent(PAGE_BUILD)}`, { scope: "/", updateViaCache: "none" })
      .then((reg) => {
        registration = reg;
        watchWaiting(reg);
        // A phone app stays open for days: look for a new version when it comes back to the front.
        document.addEventListener("visibilitychange", () => {
          if (document.visibilityState === "visible") reg.update().catch(() => undefined);
        });
      })
      .catch(() => undefined);
  if (document.readyState === "complete") void register();
  else window.addEventListener("load", () => void register(), { once: true });
}

/**
 * «Обновить приложение»: activate the waiting worker; the page reloads on controllerchange. The browser holds
 * the activation back while the old worker has an unfinished request (a stalled one on a phone — for minutes),
 * so after ACTIVATION_TIMEOUT_MS the page reloads anyway: pages come from the network, not from the worker.
 */
export function applyUpdate(): void {
  updateRequested = true;
  reloading = false; // a previous reload may have been cancelled in the «unsaved changes» dialog
  const waiting = registration?.waiting;
  if (!waiting) return reloadOnce();
  waiting.postMessage({ type: "SKIP_WAITING" });
  window.setTimeout(reloadOnce, ACTIVATION_TIMEOUT_MS);
}

export async function promptInstall(): Promise<boolean> {
  if (!installEvent) return false;
  const ev = installEvent;
  installEvent = null;
  set({ canInstall: false });
  await ev.prompt();
  const choice = await ev.userChoice.catch(() => ({ outcome: "dismissed" as const }));
  return choice.outcome === "accepted";
}

/** The registration (for push); waits for the worker when it is still starting. */
export async function getRegistration(): Promise<ServiceWorkerRegistration | null> {
  if (typeof navigator === "undefined" || !("serviceWorker" in navigator) || !SW_ENABLED) return null;
  if (registration) return registration;
  try {
    return await Promise.race([
      navigator.serviceWorker.ready,
      new Promise<null>((resolve) => setTimeout(() => resolve(null), 8000)),
    ]);
  } catch {
    return null;
  }
}

export const swEnabled = SW_ENABLED;

// ---- install hint dismissal ---------------------------------------------------------------

const HINT_KEY = "admin-install-hint-dismissed";

export function installHintDismissed(): boolean {
  try {
    return !!localStore.getItem(HINT_KEY);
  } catch {
    return false;
  }
}

export function dismissInstallHint(): void {
  try {
    localStore.setItem(HINT_KEY, String(nowMs()));
  } catch {
    /* private mode */
  }
}
