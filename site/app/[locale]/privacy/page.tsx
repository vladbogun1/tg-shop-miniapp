import type { Metadata } from "next";
import { AdChoice } from "@/features/legal/view/AdChoice";
import { LegalView } from "@/features/legal/view/LegalView";
import { makeT } from "@/i18n";
import { legalPageMeta, loadLegal } from "@/features/legal/server";
import { localeOf, type LocaleParams } from "@/lib/route";

export async function generateMetadata({ params }: { params: LocaleParams }): Promise<Metadata> {
  const locale = await localeOf(params);
  const t = makeT(locale);
  return legalPageMeta(locale, "privacy", t("info.privacy"), t("meta.desc.privacy"));
}

export default async function Page({ params }: { params: LocaleParams }) {
  const locale = await localeOf(params);
  const doc = await loadLegal("privacy", locale);
  return <LegalView locale={locale} title={makeT(locale)("info.privacy")} doc={doc} live={<AdChoice />} />;
}
