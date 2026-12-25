"use client";

/**
 * Catalog v2 glue for the Mini App: the schema query, the filter state kept in sessionStorage and
 * the adapter that feeds products into the shared engine (`@shop/shared` catalog.ts — the only
 * filter/facet implementation; nothing here re-implements matching).
 */
import { useQuery } from "@tanstack/react-query";
import { catalogKeys } from "@shop/customer/catalog/keys";
import { STALE_TIME } from "@shop/core/query";
import { useCallback, useMemo } from "react";
import { useStoredCell } from "@shop/ui/use-stored-cell";
import type { CatalogFilter, FilterableProduct, ProductCondition } from "@shop/core/catalog";
import { EMPTY_FILTER } from "@shop/customer/catalog/model/filter";
import { productInStock } from "@shop/customer/catalog/model/stock";
import { useI18n } from "@/i18n/context";
import { customerApi, type Product } from "@/lib/api";
import { sessionStore } from "@shop/core/storage";
import { storageCell } from "@shop/core/storage-cell";

export function useCatalogSchema() {
  const { locale } = useI18n();
  return useQuery({
    queryKey: catalogKeys.schemaInApp(locale),
    queryFn: () => customerApi.getCatalogSchema(),
    staleTime: STALE_TIME.static,
  });
}

/** What the engine sees: the product's catalog fields + its effective stock, with the original attached. */
export interface EngineItem extends FilterableProduct {
  src: Product;
}

export function toEngineItems(products: Product[]): EngineItem[] {
  return products.map((p) => ({
    id: p.id,
    title: p.title,
    priceMinor: p.priceMinor,
    stock: productInStock(p) ? 1 : 0,
    categoryId: p.categoryId ?? null,
    brandRef: p.brandRef ?? null,
    condition: p.condition ?? "NEW",
    specs: p.specs,
    src: p,
  }));
}

export function isUsedOrMarkdown(c: ProductCondition | null | undefined): boolean {
  return !!c && c !== "NEW";
}

// ---- filter state (sessionStorage, survives opening a product / switching tabs) ------------

const STORAGE_KEY = "catalog.filter.v2";
const filterCell = storageCell(sessionStore, STORAGE_KEY);

function parse(raw: string | null): CatalogFilter | null {
  try {
    if (!raw) return null;
    const v = JSON.parse(raw) as CatalogFilter;
    return v && typeof v === "object" ? { ...EMPTY_FILTER, ...v, q: undefined } : null;
  } catch {
    return null;
  }
}

/**
 * The catalog filter, restored after mount (the first render matches the server's) and written
 * back on every change. `q` is not stored here — search stays its own field.
 */
export function useStoredFilter(): [CatalogFilter, (next: CatalogFilter | ((f: CatalogFilter) => CatalogFilter)) => void] {
  // Источник правды — ячейка sessionStorage (сервер и гидрация видят пустой фильтр); при сбое записи значение живёт в памяти.
  const raw = useStoredCell(filterCell);
  const filter = useMemo(() => parse(raw) ?? EMPTY_FILTER, [raw]);

  const setFilter = useCallback((next: CatalogFilter | ((f: CatalogFilter) => CatalogFilter)) => {
    const prev = parse(filterCell.read()) ?? EMPTY_FILTER;
    const v = typeof next === "function" ? next(prev) : next;
    filterCell.write(JSON.stringify({ ...v, q: undefined }));
  }, []);

  return [filter, setFilter];
}
