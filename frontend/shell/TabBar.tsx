"use client";

/**
 * Bottom tab-bar — ChiSetup: floating translucent graphite bar (blur, radius 16, hairline). The
 * active tab turns orange and gets a 2px glowing bar on top. Shop / Cart / Account. Safe-area
 * aware, ≥44px.
 *
 * It hides itself in four cases and publishes its height as `--tabbar-h` so every page that
 * docks something to the bottom (cart summary, checkout actions, page padding) follows along
 * instead of hardcoding an offset:
 *   - in the chat, which owns the whole screen;
 *   - during checkout — from there the customer is finishing an order, not browsing, and the bar
 *     cost ~84px of the little vertical space the delivery step needs;
 *   - while the on-screen keyboard is up, where it used to cover the very field being typed in;
 *   - on /pay-return, which opens in a plain browser after paying, where the shop tabs lead nowhere.
 *
 * Compact (64px instead of 84): smaller paddings, icons and labels. In the catalogue it also slides
 * away while the list scrolls down and comes back on the first scroll up, at the very top or at the
 * very end of the list, and 5 s after the scrolling stops — the
 * catalogue docks nothing to the bottom, so `--tabbar-h` stays as it is there.
 */
import { motion } from "framer-motion";
import { Scale, ShoppingBag, ShoppingCart, User } from "lucide-react";
import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";
import { useEffect, useRef, useState } from "react";
import { useT } from "@/i18n/context";
import { useHydrated } from "@shop/ui/use-hydrated";
import { useStateFrom } from "@shop/ui/use-state-from";
import { useCartCount } from "@/features/cart/store";
import { useCompare, useCompareCount } from "@/features/compare/store";
import { useHeldCount } from "@/features/preorders/state";
import { useTypingOnKeyboard } from "@/lib/viewport";

const TABS = [
  { href: "/", labelKey: "tabs.shop", Icon: ShoppingBag },
  { href: "/cart", labelKey: "tabs.cart", Icon: ShoppingCart },
  { href: "/account", labelKey: "tabs.account", Icon: User },
] as const;

/** Bar height + its bottom margin; mirrored into `--tabbar-h` for the docked blocks. */
const BAR_H = "64px";
/** After scrolling stops, the slid-away bar returns by itself. */
const IDLE_SHOW_MS = 5000;

export function TabBar() {
  const t = useT();
  const pathname = usePathname();
  const hydrated = useHydrated();
  // the cart lives in localStorage: the badge appears only after hydration (no #418)
  const cartCount = useCartCount() * (hydrated ? 1 : 0);
  const router = useRouter();
  // «Сравнить» appears as a tab only while the comparison list is not empty (and after mount: the
  // list lives in localStorage). A tab instead of a floating button: a button over the grid covered
  // the tiles' own ⚖ while scrolling.
  const compareCount = useCompareCount();
  const compareOpen = useCompare((s) => s.open);
  const openCompare = useCompare((s) => s.openScreen);
  const showCompare = hydrated && compareCount > 0;
  // the comparison screen belongs to the catalog: leaving it (cart, account tabs) closes it, so it
  // does not pop up again on the way back. Not an unmount cleanup in the sheet — StrictMode runs
  // those right after mount, which closed it the moment it opened from another page.
  useEffect(() => {
    if (pathname !== "/") useCompare.getState().closeScreen();
  }, [pathname]);
  const keyboardOpen = useTypingOnKeyboard();
  // a dot on «Акаунт» while a unit is held for the customer («Мої очікування»)
  const heldCount = useHeldCount();

  // catalogue only: hide while scrolling down, show on scroll up / near the top
  const autoHide = pathname === "/";
  // Ушли с каталога и вернулись — панель снова на месте (сброс со сменой autoHide).
  const [tucked, setTucked] = useStateFrom(autoHide, () => false);
  const lastY = useRef(0);
  useEffect(() => {
    if (!autoHide) return;
    lastY.current = window.scrollY;
    // once the reading stops, the bar comes back by itself and stays until the next scroll down
    let idleTimer = 0;
    const onScroll = () => {
      window.clearTimeout(idleTimer);
      idleTimer = window.setTimeout(() => setTucked(false), IDLE_SHOW_MS);
      const y = window.scrollY;
      const dy = y - lastY.current;
      if (Math.abs(dy) < 8) return; // ignore jitter and momentum tails
      // the end of the list: nothing more to scroll to, so the bar comes back with the next steps
      const atEnd = y + window.innerHeight >= document.documentElement.scrollHeight - 80;
      setTucked(dy > 0 && y > 120 && !atEnd);
      lastY.current = y;
    };
    window.addEventListener("scroll", onScroll, { passive: true });
    return () => {
      window.removeEventListener("scroll", onScroll);
      window.clearTimeout(idleTimer);
    };
  }, [autoHide, setTucked]);

  // something just went into the cart: bring the bar back (it may have slid away) and give the cart
  // tab a bump, so it is obvious where the item went and where to go next
  const prevCount = useRef(cartCount);
  const [bump, setBump] = useState(0);
  const settledAt = useRef(0);
  useEffect(() => {
    settledAt.current = performance.now() + 2000; // the saved cart loading in after start is not an «add»
  }, []);
  useEffect(() => {
    if (cartCount > prevCount.current && performance.now() > settledAt.current) {
      setTucked(false);
      lastY.current = window.scrollY;
      setBump((b) => b + 1);
    }
    prevCount.current = cartCount;
  }, [cartCount, setTucked]);

  const hidden =
    pathname.includes("/chat") ||
    pathname.startsWith("/checkout") ||
    pathname.startsWith("/pay-return") ||
    keyboardOpen;

  useEffect(() => {
    document.documentElement.style.setProperty("--tabbar-h", hidden ? "0px" : BAR_H);
  }, [hidden]);

  if (hidden) return null;

  return (
    <nav
      className="tabbar fixed inset-x-3 bottom-0 z-40 mx-auto flex max-w-[456px] items-stretch justify-around rounded-[14px] border border-[var(--line)] p-1 shadow-[0_18px_40px_-12px_rgba(0,0,0,.8)] backdrop-blur-[14px] transition-transform duration-300 ease-out motion-reduce:transition-none"
      style={{
        marginBottom: "max(8px, var(--safe-bottom))",
        background: "rgba(26,26,26,.92)",
        transform: tucked ? "translateY(calc(100% + 16px + var(--safe-bottom)))" : undefined,
      }}
    >
      {TABS.map((tab, i) => {
        const link = (
          <TabLink
            key={tab.href}
            tab={tab}
            pathname={pathname}
            compareOpen={compareOpen}
            bump={bump}
            heldCount={heldCount}
            cartCount={cartCount}
            t={t}
          />
        );
        if (i !== 0 || !showCompare) return link;
        return [
          link,
          <CompareTab
            key="compare"
            compareOpen={compareOpen}
            compareCount={compareCount}
            t={t}
            onClick={() => {
              // the comparison screen lives on the catalog page; from elsewhere go there first, the
              // open flag survives the navigation
              openCompare();
              if (pathname !== "/") router.push("/");
            }}
          />,
        ];
      })}
    </nav>
  );
}

type Tr = ReturnType<typeof useT>;
type TabDef = (typeof TABS)[number];

const HIGHLIGHT_CLASS =
  "absolute left-1/2 top-[-5px] h-[2px] w-9 -translate-x-1/2 rounded-full bg-[var(--accent)] shadow-[0_0_10px_2px_rgba(255,102,0,.55)]";
const BADGE_CLASS =
  "font-display absolute -right-2.5 -top-2 flex h-[18px] min-w-[18px] items-center justify-center rounded-full bg-[var(--accent)] px-1 text-[10px] font-bold leading-none text-[var(--accent-ink)] ring-2 ring-[#1a1a1a]";

function isTabActive(href: string, pathname: string, compareOpen: boolean) {
  if (compareOpen) return false;
  return href === "/" ? pathname === "/" : pathname.startsWith(href);
}

function TabLink({
  tab: { href, labelKey, Icon },
  pathname,
  compareOpen,
  bump,
  heldCount,
  cartCount,
  t,
}: {
  tab: TabDef;
  pathname: string;
  compareOpen: boolean;
  bump: number;
  heldCount: number;
  cartCount: number;
  t: Tr;
}) {
  const active = isTabActive(href, pathname, compareOpen);
  return (
    <Link
      href={href}
      onClick={(e) => {
        // Tapping the tab you are already on did nothing — prod shows people tapping "Shop"
        // on the shop again and again. Like native apps, it now scrolls back to the top.
        if (pathname !== href) return;
        e.preventDefault();
        window.scrollTo({ top: 0, behavior: "smooth" });
      }}
      className="tap relative flex flex-1 flex-col items-center justify-center gap-0.5 py-1.5"
    >
      {active && (
        <motion.span
          layoutId="tab-highlight"
          transition={{ type: "spring", stiffness: 420, damping: 34 }}
          className={HIGHLIGHT_CLASS}
        />
      )}
      <span
        key={href === "/cart" ? `cart-${bump}` : href}
        className={`relative z-10 ${href === "/cart" && bump > 0 ? "tab-bump" : ""}`}
      >
        <Icon
          className="h-5 w-5 transition-colors"
          strokeWidth={active ? 2.25 : 2}
          style={{ color: active ? "var(--accent)" : "var(--muted)" }}
        />
        {href === "/account" && heldCount > 0 && (
          <span aria-hidden className="absolute -right-1 -top-0.5 h-2.5 w-2.5 rounded-full bg-[var(--accent)] ring-2 ring-[#1a1a1a]" />
        )}
        {href === "/cart" && cartCount > 0 && (
          <span className={BADGE_CLASS}>{cartCount > 99 ? "99+" : cartCount}</span>
        )}
      </span>
      <span
        className="font-display relative z-10 text-[10px] font-semibold uppercase leading-3 tracking-[0.08em] transition-colors"
        style={{ color: active ? "var(--accent)" : "var(--muted)" }}
      >
        {t(labelKey)}
      </span>
    </Link>
  );
}

function CompareTab({
  compareOpen,
  compareCount,
  t,
  onClick,
}: {
  compareOpen: boolean;
  compareCount: number;
  t: Tr;
  onClick: () => void;
}) {
  return (
    <button
      type="button"
      onClick={onClick}
      aria-label={t("compare.headerCount", { n: compareCount })}
      className="tap relative flex flex-1 flex-col items-center justify-center gap-0.5 py-1.5"
    >
      {compareOpen && (
        <motion.span
          layoutId="tab-highlight"
          transition={{ type: "spring", stiffness: 420, damping: 34 }}
          className={HIGHLIGHT_CLASS}
        />
      )}
      <span className="relative z-10">
        <Scale className="h-5 w-5 transition-colors" strokeWidth={compareOpen ? 2.25 : 2} style={{ color: compareOpen ? "var(--accent)" : "var(--muted)" }} />
        <span key={compareCount} className={`cmp-bump ${BADGE_CLASS}`}>
          {compareCount}
        </span>
      </span>
      <span
        className="font-display relative z-10 text-[10px] font-semibold uppercase leading-3 tracking-[0.08em] transition-colors"
        style={{ color: compareOpen ? "var(--accent)" : "var(--muted)" }}
      >
        {t("compare.tab")}
      </span>
    </button>
  );
}
