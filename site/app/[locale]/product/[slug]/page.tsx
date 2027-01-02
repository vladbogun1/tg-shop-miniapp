import { BadgeInfo, CreditCard, PackageOpen, RotateCcw, ShieldCheck, Truck } from "lucide-react";
import type { Metadata } from "next";
import { notFound, permanentRedirect } from "next/navigation";
import { availabilityOf, type Availability } from "@shop/core/availability";
import { type Locale } from "@shop/core/i18n";
import { priceDecimal } from "@shop/core/money";
import { type CatalogSchema, categoryPath, isMousepad, MARKDOWN_COLLECTION_SLUG, type ProductCondition, specRows } from "@shop/core/catalog";
import { compareGroupOf } from "@shop/core/compare";
import { imgproxyUrl } from "@shop/core/image";
import { type StorefrontProduct } from "@shop/core/site";
import { MAT_RETURN_TEXTS } from "@shop/customer/i18n/mat-return";
import { ProductGrid } from "@/features/catalog/view/ProductCard";
import { Breadcrumbs, breadcrumbJsonLd, JsonLd, type Crumb } from "@/features/layout/view/Breadcrumbs";
import { TrackProductView } from "@/components/Analytics";
import { BuyBox } from "@/features/product/view/BuyBox";
import { AskProductButton } from "@/features/support";
import { Gallery } from "@/features/product/view/Gallery";
import { localePath, makeT, type MessageKey } from "@/i18n";
import { toCardProducts } from "@/features/catalog";
import { cardContext, yesNo } from "@/features/catalog";
import { loadSchema } from "@/features/catalog/server";
import { IMAGE_BASE, SITE_URL } from "@/lib/config";
import { localeOf } from "@/lib/route";
import { getPreorderIndex, getProductPreorder } from "@/features/preorder/server";
import { getProductBySlug, getRetiredProductCategory } from "@/features/product/server";
import { getProductReviews } from "@/features/reviews/server";
import { getProducts } from "@/features/catalog/server";
import { safe } from "@/lib/server-http";
import { etaStartsOn } from "@/features/preorder";
import { ProductReviews } from "@/features/reviews/view/ProductReviews";
import { reviewsLd } from "@/features/reviews/server";
import { ORG_ID, pageMeta, returnPolicyLd, shippingLd } from "@/features/seo/server";
import { productBrandName, productDescription, productSku, productTitle } from "@/features/product/server";

// Literal on purpose: Next reads segment config statically (must match REVALIDATE_SECONDS).
export const revalidate = 60;

type Params = Promise<{ locale: string; slug: string }>;

export function generateStaticParams() {
  return [];
}

/** schema.org Offer.availability per state (a unit held for the viewer is, for a crawler, simply in stock). */
const SCHEMA_AVAILABILITY: Record<Availability, string> = {
  in_stock: "https://schema.org/InStock",
  held: "https://schema.org/InStock",
  preorder: "https://schema.org/PreOrder",
  out_of_stock: "https://schema.org/OutOfStock",
};

function sortedImages(p: StorefrontProduct) {
  return (p.images ?? [])
    .slice()
    .sort((a, b) => (a.sortOrder ?? 0) - (b.sortOrder ?? 0))
    .map((i) => i.url)
    .filter((u): u is string => !!u);
}

function absoluteImage(key: string, size: number): string {
  if (/^https?:\/\//i.test(key)) return key;
  return `${SITE_URL}${imgproxyUrl(IMAGE_BASE, key.replace(/^\/+/, ""), size, true)}`;
}

/**
 * Share picture as JPEG: imgproxy renders WebP by default, and a part of link-preview clients
 * (older Viber/LinkedIn, mail) do not take WebP.
 */
function shareImage(key: string): string {
  if (/^https?:\/\//i.test(key)) return key;
  return `${SITE_URL}${imgproxyUrl(IMAGE_BASE, key.replace(/^\/+/, ""), 1200, false).replace(/@webp$/, "@jpg")}`;
}

/**
 * Category path of the product (root → leaf): from the catalog schema by `categoryId`; an older
 * backend without it → the product's tags (catalog v2 sends `tags` = [root, leaf] as well).
 */
function productCategoryPath(p: StorefrontProduct, schema: CatalogSchema): { name: string; slug: string }[] {
  const path = categoryPath(schema, p.categoryId);
  if (path.length) return path.map((c) => ({ name: c.name, slug: c.slug }));
  return (p.tags ?? [])
    .filter((tag) => tag.slug !== MARKDOWN_COLLECTION_SLUG)
    .slice(0, 2)
    .map((tag) => ({ name: tag.name, slug: tag.slug ?? tag.id }));
}

/** NEW / MARKDOWN / USED; an older backend marks markdown with the «utsenka» tag. */
function productCondition(p: StorefrontProduct): ProductCondition {
  if (p.condition) return p.condition;
  return (p.tags ?? []).some((tag) => tag.slug === MARKDOWN_COLLECTION_SLUG) ? "MARKDOWN" : "NEW";
}

export async function generateMetadata({ params }: { params: Params }): Promise<Metadata> {
  const locale = await localeOf(params);
  const { slug } = await params;
  const t = makeT(locale);
  const [product, schema] = await Promise.all([safe(getProductBySlug(decodeURIComponent(slug), locale), null), loadSchema(locale)]);
  if (!product) return { title: t("notFound.title"), robots: { index: false } };
  const images = sortedImages(product);
  return pageMeta({
    locale,
    path: `/product/${product.slug}`,
    title: productTitle(product, locale, productCategoryPath(product, schema).at(-1)),
    description: productDescription(product, locale),
    image: images[0] ? { url: shareImage(images[0]), width: 1200, height: 1200, alt: product.title } : null,
  });
}

const PROMISES: { icon: typeof Truck; title: MessageKey; text: MessageKey; href?: string }[] = [
  { icon: Truck, title: "product.promise.delivery.title", text: "product.promise.delivery.text", href: "/delivery" },
  { icon: CreditCard, title: "product.promise.payment.title", text: "product.promise.payment.text", href: "/delivery" },
  { icon: RotateCcw, title: "product.promise.returns.title", text: "product.promise.returns.text", href: "/returns" },
  { icon: ShieldCheck, title: "product.promise.warranty.title", text: "product.promise.warranty.text", href: "/warranty" },
];

type T = ReturnType<typeof makeT>;
type Specs = ReturnType<typeof specRows>;
type ReviewPage = Awaited<ReturnType<typeof getProductReviews>>;
type ProductPreorder = Awaited<ReturnType<typeof getProductPreorder>>;
type CatPath = ReturnType<typeof productCategoryPath>;

/** Other in-stock products of the same category (at most 8, without this one). */
async function loadRelated(product: StorefrontProduct, category: CatPath[number] | null, locale: Locale) {
  const related = category
    ? await safe(getProducts({ category: category.slug, inStock: true, size: 9 }, locale), null)
    : null;
  return (related?.items ?? []).filter((p) => p.id !== product.id).slice(0, 8);
}

function additionalPropertyOf(product: StorefrontProduct, specs: Specs) {
  return specs.flatMap(({ rows }) =>
    rows.map(({ attr, text }) => {
      const raw = product.specs?.[attr.key];
      // Plain numbers go as value + unitText; everything else as the formatted text.
      return typeof raw === "number"
        ? { "@type": "PropertyValue", name: attr.label, value: raw, ...(attr.unit ? { unitText: attr.unit } : {}) }
        : { "@type": "PropertyValue", name: attr.label, value: text };
    })
  );
}

interface LdInput {
  product: StorefrontProduct;
  locale: Locale;
  t: T;
  catPath: CatPath;
  specs: Specs;
  images: string[];
  markdown: boolean;
  avail: Availability;
  preStarts: string | null;
  reviewPage: ReviewPage;
}

function productLdOf({ product, locale, t, catPath, specs, images, markdown, avail, preStarts, reviewPage }: LdInput) {
  const brand = productBrandName(product);
  const additionalProperty = additionalPropertyOf(product, specs);
  const productUrl = `${SITE_URL}${localePath(locale, `/product/${product.slug}`)}`;
  return {
    "@context": "https://schema.org",
    "@type": "Product",
    "@id": `${productUrl}#product`,
    name: product.title,
    url: productUrl,
    sku: productSku(product),
    description: productDescription(product, locale),
    image: images.slice(0, 6).map((k) => absoluteImage(k, 1200)),
    ...(catPath.length ? { category: catPath.map((c) => c.name).join(" > ") } : {}),
    ...(additionalProperty.length ? { additionalProperty } : {}),
    ...(brand ? { brand: { "@type": "Brand", name: brand } } : {}),
    offers: {
      "@type": "Offer",
      url: productUrl,
      priceCurrency: product.currency ?? "UAH",
      price: priceDecimal(product.priceMinor),
      availability: SCHEMA_AVAILABILITY[avail],
      ...(preStarts ? { availabilityStarts: preStarts } : {}),
      // As in the Google feed: markdown/used goods are sold with stated defects, not refurbished.
      itemCondition: markdown ? "https://schema.org/UsedCondition" : "https://schema.org/NewCondition",
      shippingDetails: shippingLd(),
      hasMerchantReturnPolicy: returnPolicyLd(markdown),
      seller: { "@type": "OnlineStore", "@id": ORG_ID, name: "ChiSetup", url: SITE_URL },
    },
    ...reviewsLd(product, reviewPage, t("reviews.customer")),
  };
}

/** Sold out but a batch brings it: schema.org PreOrder (+ the date it starts being available). */
function preorderInfo(product: StorefrontProduct, preorder: ProductPreorder) {
  const preEta = preorder?.lines[0]?.eta ?? null;
  const avail = availabilityOf(product, null, { coming: !!preEta });
  const preStarts = avail === "preorder" && preEta ? etaStartsOn(preEta) : null;
  return { avail, preStarts };
}

function BrandAndCondition({
  product,
  condition,
  locale,
  t,
}: {
  product: StorefrontProduct;
  condition: ProductCondition;
  locale: Locale;
  t: T;
}) {
  const markdown = condition !== "NEW";
  if (!product.brandRef && !markdown) return null;
  return (
    <div className="mt-4 flex flex-col gap-3">
      {product.brandRef && (
        <p className="flex flex-wrap items-center gap-2 text-[14px] font-medium text-[var(--muted)]">
          <span className="eyebrow text-[11px]">{t("product.brand")}</span>
          <a
            href={localePath(locale, `/catalog?brand=${encodeURIComponent(product.brandRef.slug)}`)}
            title={t("product.brandAll", { brand: product.brandRef.name })}
            className="font-display text-[15px] font-bold text-[var(--ink)] underline decoration-[var(--line-strong)] underline-offset-4 transition-colors hover:text-[var(--accent-hi)] hover:decoration-[var(--accent)]"
          >
            {product.brandRef.name}
          </a>
        </p>
      )}
      {markdown && (
        <div className="flex gap-3 rounded-[var(--r-card)] border border-[color-mix(in_srgb,var(--warn)_45%,transparent)] bg-[color-mix(in_srgb,var(--warn)_10%,transparent)] p-3.5">
          <BadgeInfo className="mt-0.5 h-5 w-5 shrink-0 text-[var(--warn)]" strokeWidth={2} />
          <div className="min-w-0">
            <p className="font-display text-[13px] font-bold uppercase tracking-[.08em] text-[var(--warn)]">
              {t(condition === "USED" ? "product.cond.USED" : "product.cond.MARKDOWN")}
            </p>
            <p className="mt-0.5 whitespace-pre-line text-[14px] font-medium leading-snug text-[var(--ink)]">
              {product.conditionNote?.trim() || t(condition === "USED" ? "product.cond.USED.text" : "product.cond.MARKDOWN.text")}
            </p>
          </div>
        </div>
      )}
    </div>
  );
}

/** Mouse pads only: an opened single-use bag means no "didn't suit me" return (returns.md). */
function MatSealNotice({ locale, t }: { locale: Locale; t: T }) {
  return (
    <div className="mt-4 flex gap-3 rounded-[var(--r-card)] border border-[color-mix(in_srgb,var(--warn)_45%,transparent)] bg-[color-mix(in_srgb,var(--warn)_10%,transparent)] p-3.5">
      <PackageOpen className="mt-0.5 h-5 w-5 shrink-0 text-[var(--warn)]" strokeWidth={2} />
      <div className="min-w-0 text-[14px] leading-snug text-[var(--ink)]">
        <p className="font-bold">{MAT_RETURN_TEXTS[locale]["matReturn.title"]}</p>
        <p className="mt-0.5 font-medium">{MAT_RETURN_TEXTS[locale]["matReturn.text"]}</p>
        <a href={localePath(locale, "/returns")} className="mt-1 inline-block py-1 font-semibold underline underline-offset-4 transition-colors hover:text-[var(--accent-hi)]">
          {t("info.returns")}
        </a>
      </div>
    </div>
  );
}

function PromiseList({ locale, t, mousepad }: { locale: Locale; t: T; mousepad: boolean }) {
  return (
    <ul className="mt-6 grid gap-3 sm:grid-cols-2">
      {PROMISES.map(({ icon: Icon, title, text, href }) => (
        <li key={title} className="nb-flat flex gap-3 p-3.5">
          <Icon className="mt-0.5 h-5 w-5 shrink-0 text-[var(--accent)]" strokeWidth={2} />
          <div className="min-w-0">
            {href ? (
              <a href={localePath(locale, href)} className="font-display text-[13px] font-bold uppercase tracking-[.06em] text-[var(--ink)] transition-colors hover:text-[var(--accent-hi)]">
                {t(title)}
              </a>
            ) : (
              <p className="text-[13px] font-display font-bold uppercase tracking-[.06em] text-[var(--ink)]">{t(title)}</p>
            )}
            <p className="mt-0.5 text-[13px] font-medium leading-snug text-[var(--muted)]">
              {mousepad && text === "product.promise.returns.text" ? MAT_RETURN_TEXTS[locale]["matReturn.promise"] : t(text)}
            </p>
          </div>
        </li>
      ))}
    </ul>
  );
}

/** Margins add up with the grid gap to the 48px every section of the page keeps. */
function DescriptionSection({ description, t }: { description: StorefrontProduct["description"]; t: T }) {
  return (
    <section className="mt-8 min-w-0 max-w-3xl sm:mt-4 lg:mt-0" aria-labelledby="pd-desc">
      <h2 id="pd-desc" className="mb-4 flex items-center gap-3 font-display text-[22px] font-extrabold uppercase tracking-[.02em] text-[var(--ink)]">
        <span aria-hidden className="tech-mark" />
        {t("product.description")}
      </h2>
      <div className="nb p-5 sm:p-7">
        {description ? (
          <p className="whitespace-pre-line text-[15px] leading-relaxed text-[#D4D4D8]">{description}</p>
        ) : (
          <p className="text-[15px] font-medium text-[var(--muted)]">{t("product.noDescription")}</p>
        )}
      </div>
    </section>
  );
}

function SpecsSection({ specs, t }: { specs: Specs; t: T }) {
  if (specs.length === 0) return null;
  return (
    <section className="mt-12 max-w-3xl" aria-labelledby="pd-specs">
      <h2 id="pd-specs" className="mb-4 flex items-center gap-3 font-display text-[22px] font-extrabold uppercase tracking-[.02em] text-[var(--ink)]">
        <span aria-hidden className="tech-mark" />
        {t("product.specs")}
      </h2>
      <div className="nb overflow-hidden">
        {specs.map(({ group, rows }) => (
          <table key={group.key} className="w-full border-collapse text-[14px]">
            {specs.length > 1 && (
              <caption className="eyebrow border-b border-[var(--line)] bg-[var(--surface-2)] px-5 py-2.5 text-left text-[11px] sm:px-7">{group.label}</caption>
            )}
            <tbody>
              {rows.map(({ attr, text }) => (
                <tr key={attr.key} className="border-b border-[var(--line)]">
                  <th scope="row" className="w-[45%] px-5 py-2.5 text-left align-top font-medium text-[var(--muted)] sm:px-7">
                    {attr.label}
                  </th>
                  <td className="px-5 py-2.5 align-top font-semibold text-[var(--ink)] [overflow-wrap:anywhere] sm:px-7">{text}</td>
                </tr>
              ))}
            </tbody>
          </table>
        ))}
      </div>
    </section>
  );
}

export default async function ProductPage({ params }: { params: Params }) {
  const locale = await localeOf(params);
  const { slug } = await params;
  const t = makeT(locale);
  const [product, schema] = await Promise.all([safe(getProductBySlug(decodeURIComponent(slug), locale), null), loadSchema(locale)]);
  if (!product) {
    // Hidden/archived product: Google still has the URL — send it to its category instead of a 404.
    const category = await safe(getRetiredProductCategory(decodeURIComponent(slug), locale), null);
    if (category) permanentRedirect(localePath(locale, `/catalog/${category}`));
    notFound();
  }
  // One address per product: /product/ATTACK-Shark → /product/attack-shark (the API matches slugs
  // case-insensitively, so the odd spelling would otherwise be a 200 duplicate).
  if (decodeURIComponent(slug) !== product.slug) permanentRedirect(localePath(locale, `/product/${product.slug}`));

  const catPath = productCategoryPath(product, schema);
  const relatedItems = await loadRelated(product, catPath.at(-1) ?? null, locale);
  const [reviewPage, preorder, preIndex] = await Promise.all([
    safe(getProductReviews(product.slug, locale), null),
    safe(getProductPreorder(product.id, product.slug, locale), null),
    getPreorderIndex(locale),
  ]);

  const crumbs: Crumb[] = [
    { label: t("catalog.title"), path: "/catalog" },
    ...catPath.map((c) => ({ label: c.name, path: `/catalog/${c.slug}` })),
    { label: product.title },
  ];
  const path = `/product/${product.slug}`;
  const images = sortedImages(product);
  const { avail, preStarts } = preorderInfo(product, preorder);

  const condition = productCondition(product);
  const markdown = condition !== "NEW";
  const mousepad = isMousepad(schema, product.categoryId);
  const specs = specRows(schema, product.categoryId, product.specs, locale, yesNo(locale));
  const productLd = productLdOf({ product, locale, t, catPath, specs, images, markdown, avail, preStarts, reviewPage });

  return (
    <div className="container-site pt-3 sm:pt-6">
      <JsonLd data={productLd} />
      <JsonLd data={breadcrumbJsonLd(locale, SITE_URL, crumbs, path)} />
      <Breadcrumbs locale={locale} items={crumbs} compact />

      {/* lg: the description sits under the gallery; the 1fr row takes the extra height of the buy column. */}
      <div className="grid gap-4 sm:gap-8 lg:grid-cols-[minmax(0,1.1fr)_minmax(0,1fr)] lg:grid-rows-[auto_1fr] lg:gap-12">
        <Gallery images={images} alt={product.title} />
        <div className="min-w-0 lg:col-start-2 lg:row-span-2 lg:row-start-1">
          <BuyBox product={product} compareGroup={compareGroupOf(schema, product.categoryId)} preorder={preorder} />
          <BrandAndCondition product={product} condition={condition} locale={locale} t={t} />
          {mousepad && <MatSealNotice locale={locale} t={t} />}
          <AskProductButton productId={product.id} productTitle={product.title} />
          <TrackProductView productId={product.id} />
          <PromiseList locale={locale} t={t} mousepad={mousepad} />
        </div>
        <DescriptionSection description={product.description} t={t} />
      </div>

      <SpecsSection specs={specs} t={t} />

      <ProductReviews slug={product.slug} initial={reviewPage} />

      {relatedItems.length > 0 && (
        <section className="mt-14" aria-labelledby="pd-related">
          <h2 id="pd-related" className="mb-5 flex items-center gap-3 font-display text-[22px] font-extrabold uppercase tracking-[.02em] text-[var(--ink)] sm:text-[28px]">
            <span aria-hidden className="tech-mark" />
            {t("product.related")}
          </h2>
          <ProductGrid products={toCardProducts(relatedItems.slice(0, 4), cardContext(schema, locale, preIndex))} />
        </section>
      )}
    </div>
  );
}
