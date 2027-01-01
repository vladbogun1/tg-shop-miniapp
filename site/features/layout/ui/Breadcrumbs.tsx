import { ChevronRight } from "lucide-react";
import { IntentLink } from "@/components/ui/IntentLink";
import { localePath, makeT } from "@/i18n";
import type { Locale } from "@shop/core/i18n";

export interface Crumb {
  label: string;
  /** Site path WITHOUT locale prefix; omitted for the current page. */
  path?: string;
}

/**
 * Visible breadcrumbs (server component). "Home" is prepended automatically.
 * `compact`: phones do not repeat the current page — its title is the heading right below.
 */
export function Breadcrumbs({ locale, items, compact = false }: { locale: Locale; items: Crumb[]; compact?: boolean }) {
  const t = makeT(locale);
  const all: Crumb[] = [{ label: t("breadcrumbs.home"), path: "/" }, ...items];
  return (
    <nav aria-label={t("breadcrumbs.label")} className={compact ? "mb-3 sm:mb-5" : "mb-5"}>
      <ol className="flex flex-wrap items-center gap-1 text-[13px] font-medium text-[var(--muted)]">
        {all.map((c, i) => {
          const last = i === all.length - 1;
          const beforeLast = i === all.length - 2;
          return (
            <li key={i} className={`${compact && last ? "hidden sm:flex" : "flex"} min-w-0 items-center gap-1`}>
              {c.path && !last ? (
                <IntentLink href={localePath(locale, c.path)} className="transition-colors hover:text-[var(--accent-hi)]">
                  {c.label}
                </IntentLink>
              ) : (
                <span aria-current={last ? "page" : undefined} className="truncate text-[var(--ink)]">
                  {c.label}
                </span>
              )}
              {!last && <ChevronRight className={`h-3.5 w-3.5 shrink-0 text-[var(--faint)] ${compact && beforeLast ? "hidden sm:block" : ""}`} strokeWidth={2.5} aria-hidden />}
            </li>
          );
        })}
      </ol>
    </nav>
  );
}

/** schema.org BreadcrumbList for the same trail. */
export function breadcrumbJsonLd(locale: Locale, siteUrl: string, items: Crumb[], currentPath: string) {
  const t = makeT(locale);
  const all: Crumb[] = [{ label: t("breadcrumbs.home"), path: "/" }, ...items];
  return {
    "@context": "https://schema.org",
    "@type": "BreadcrumbList",
    itemListElement: all.map((c, i) => ({
      "@type": "ListItem",
      position: i + 1,
      name: c.label,
      item: `${siteUrl}${localePath(locale, c.path ?? currentPath)}`,
    })),
  };
}

export function JsonLd({ data }: { data: unknown }) {
  return (
    <script
      type="application/ld+json"
      // JSON.stringify output with "<" escaped cannot break out of the script element.
      dangerouslySetInnerHTML={{ __html: JSON.stringify(data).replace(/</g, "\\u003c") }}
    />
  );
}
