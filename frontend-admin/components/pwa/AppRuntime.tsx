"use client";

/**
 * Invisible glue of the installed app:
 *  - PwaBoot (whole app, also the login screen): registers the service worker and catches
 *    Chrome's install prompt before anything else can miss it.
 *  - AppRuntime (inside the logged-in shell): opens the screen a tapped notification points to,
 *    keeps the app-icon badge = «Внимание» and tracks the on-screen keyboard (hides the tab bar,
 *    keeps the focused field in view), and runs the panel telemetry (errors, freezes, dead taps —
 *    features/telemetry). The push subscription is renewed by PushOfferBanner.
 */
import { useRouter } from "next/navigation";
import { useEffect } from "react";
import { useInbox } from "@/features/inbox";
import { startPwa } from "@/lib/pwa";
import { setAppBadge } from "@/features/notification";
import { useAdminTelemetry } from "@/features/telemetry";

export function PwaBoot() {
  useEffect(() => {
    startPwa();
  }, []);
  return null;
}

/** A keyboard is up when the visual viewport lost a good part of the layout height. */
function useKeyboardWatcher() {
  useEffect(() => {
    const vv = window.visualViewport;
    if (!vv || !window.matchMedia("(pointer: coarse)").matches) return;
    const root = document.documentElement;
    let raf = 0;
    const update = () => {
      cancelAnimationFrame(raf);
      raf = requestAnimationFrame(() => {
        const focused = document.activeElement;
        const typing = !!focused && focused.matches("input, textarea, select, [contenteditable=true]");
        // iOS keeps the layout viewport and shrinks only the visual one; Android (resizes-content)
        // shrinks both — then the focus check alone tells us.
        const shrunk = vv.height < window.innerHeight * 0.8 || window.innerHeight < screen.height * 0.6;
        const open = typing && shrunk;
        root.classList.toggle("kb-open", open);
        // iOS: how much of the page bottom the keyboard covers, and the height left above it — the chat
        // field lifts itself by that much. 0 where the page itself shrinks, and while pinch-zoomed.
        const covered = open && vv.scale < 1.05 ? Math.max(0, Math.round(window.innerHeight - vv.offsetTop - vv.height)) : 0;
        root.style.setProperty("--kb-inset", `${covered}px`);
        if (open) root.style.setProperty("--vv-h", `${Math.round(vv.height)}px`);
        else root.style.removeProperty("--vv-h");
      });
    };
    const onFocusIn = (e: FocusEvent) => {
      const el = e.target as HTMLElement | null;
      if (!el || !el.matches?.("input, textarea, select")) return;
      update();
      // After the keyboard animation: if the field ended up under it, bring it to the middle.
      window.setTimeout(() => {
        const r = el.getBoundingClientRect();
        const visibleBottom = vv.offsetTop + vv.height;
        if (r.bottom > visibleBottom - 8 || r.top < vv.offsetTop) {
          el.scrollIntoView({ block: "center", behavior: "smooth" });
        }
        update();
      }, 320);
    };
    const onFocusOut = () => window.setTimeout(update, 50);
    vv.addEventListener("resize", update);
    vv.addEventListener("scroll", update);
    document.addEventListener("focusin", onFocusIn);
    document.addEventListener("focusout", onFocusOut);
    return () => {
      cancelAnimationFrame(raf);
      vv.removeEventListener("resize", update);
      vv.removeEventListener("scroll", update);
      document.removeEventListener("focusin", onFocusIn);
      document.removeEventListener("focusout", onFocusOut);
      root.classList.remove("kb-open");
      root.style.removeProperty("--kb-inset");
      root.style.removeProperty("--vv-h");
    };
  }, []);
}

export function AppRuntime() {
  const router = useRouter();
  const { data: inbox } = useInbox();
  const total = inbox?.total;

  // Notification tapped while the app is open: the service worker asks us to navigate.
  useEffect(() => {
    if (!("serviceWorker" in navigator)) return;
    const onMessage = (e: MessageEvent) => {
      const data = e.data as { type?: string; url?: string } | null;
      if (data?.type === "OPEN_URL" && typeof data.url === "string" && data.url.startsWith("/")) {
        router.push(data.url);
      }
    };
    navigator.serviceWorker.addEventListener("message", onMessage);
    return () => navigator.serviceWorker.removeEventListener("message", onMessage);
  }, [router]);

  useEffect(() => {
    if (typeof total === "number") setAppBadge(total);
  }, [total]);

  // This device's push subscription is renewed by <PushOfferBanner> (it also offers to turn push
  // on when there is none — e.g. after «Выйти везде»).

  useKeyboardWatcher();
  useAdminTelemetry();
  return null;
}
