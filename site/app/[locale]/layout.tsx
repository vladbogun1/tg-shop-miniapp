import type { Metadata, Viewport } from "next";
import { notFound } from "next/navigation";
import { Footer } from "@/features/layout/view/Footer";
import { Header } from "@/features/layout/view/Header";
import { Preloader } from "@/components/Preloader";
import { PreloaderReady } from "@/components/PreloaderReady";
import { Providers } from "@/components/Providers";
import { SceneFx } from "@/components/scene/SceneFx";
import { makeT } from "@/i18n";
import { CHUNK_RECOVERY_SCRIPT } from "@shop/core/chunk-recovery";
import { parseSeasonForce, seasonScript } from "@shop/core/season";
import { isLocale, LOCALE_TAG, type Locale } from "@shop/core/i18n";
import { SITE_URL } from "@/lib/config";
import { pageMeta } from "@/features/seo/server";
import { getCategories } from "@/features/catalog/server";
import { getPreorderIndex } from "@/features/preorder/server";
import { safe } from "@/lib/server-http";
import { menuTree } from "@/features/catalog";
// Fonts are bundled from npm (@fontsource-variable), not fetched from Google at build time:
// a flaky fonts.googleapis.com used to break `next build`. Only the subsets in use are downloaded.
import "@fontsource-variable/inter/wght.css";
import "@fontsource-variable/exo-2/wght.css";
import "@fontsource-variable/exo-2/wght-italic.css";
import "../globals.css";
import "@shop/ui/season/newyear.css";


/**
 * Nothing is prerendered at build time — the build has no backend to talk to. Every page is
 * rendered on its first request and then cached (ISR), see REVALIDATE_SECONDS.
 */
export function generateStaticParams() {
  return [];
}

export const viewport: Viewport = {
  width: "device-width",
  initialScale: 1,
  themeColor: "#0E0E10",
  colorScheme: "dark",
};

export async function generateMetadata({
  params,
}: {
  params: Promise<{ locale: string }>;
}): Promise<Metadata> {
  const { locale: raw } = await params;
  const locale: Locale = isLocale(raw) ? raw : "uk";
  const t = makeT(locale);
  const indexable = process.env.SITE_INDEXABLE === "true";
  // Defaults for every page (pages send their own full set via pageMeta). No canonical/hreflang
  // here: a page that forgets them (the 404) must not claim to be the home page.
  const base = pageMeta({ locale, path: "/", title: t("meta.title"), absoluteTitle: true, description: t("meta.description") });
  return {
    metadataBase: new URL(SITE_URL),
    title: { default: t("meta.title"), template: "%s · ChiSetup" },
    description: t("meta.description"),
    applicationName: "ChiSetup",
    openGraph: { ...base.openGraph, url: undefined },
    twitter: base.twitter,
    // Indexable is the default, so nothing is emitted then — otherwise the 404 page carried both
    // "index, follow" from here and Next's own "noindex".
    ...(indexable ? {} : { robots: { index: false, follow: false } }),
  };
}

export default async function LocaleLayout({
  children,
  params,
}: {
  children: React.ReactNode;
  params: Promise<{ locale: string }>;
}) {
  const { locale: raw } = await params;
  if (!isLocale(raw)) notFound();
  const locale: Locale = raw;
  // Root categories with their subcategories; empty ones are hidden from the menus.
  const [categories, pre] = await Promise.all([safe(getCategories(locale), []), getPreorderIndex(locale)]);
  const tree = menuTree(categories, locale);

  return (
    <html lang={LOCALE_TAG[locale]} data-scroll-behavior="smooth" suppressHydrationWarning>
      <head>
        {/* First thing on the page: reload once if a chunk of another build breaks it (@shop/core/chunk-recovery). */}
        <script dangerouslySetInnerHTML={{ __html: CHUNK_RECOVERY_SCRIPT }} />
        {/* Seasonal overlay (New Year): sets html[data-event] from the visitor's clock, so ISR pages never go stale on the window edges (@shop/core/season). */}
        <script dangerouslySetInnerHTML={{ __html: seasonScript(parseSeasonForce(process.env.SEASON_FORCE)) }} />
      </head>
      <body className="flex min-h-dvh flex-col">
        {/* First-load overlay (logo + loading bar) — plain HTML, painted before fonts/React. */}
        <Preloader />
        <SceneFx />
        <Providers locale={locale}>
          <PreloaderReady />
          <Header tree={tree} hasComing={(pre?.size ?? 0) > 0} />
          {/* No z-index here: it would trap the sheets and lightboxes rendered inside under the sticky header. */}
          <main id="main" className="relative flex-1">
            {children}
          </main>
          <Footer tree={tree} locale={locale} />
        </Providers>
      </body>
    </html>
  );
}
