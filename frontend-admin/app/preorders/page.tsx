import { redirect } from "next/navigation";
import { formerSuppliesHref } from "@/features/supplies";
import type { PageSearchParams } from "@/lib/with-query";

/** Раздел переехал в «Поставки» (/supplies); закладки и старые ссылки ведут на то же место в нём. */
export default async function PreordersPage({ searchParams }: { searchParams: Promise<PageSearchParams> }) {
  redirect(formerSuppliesHref(await searchParams));
}
