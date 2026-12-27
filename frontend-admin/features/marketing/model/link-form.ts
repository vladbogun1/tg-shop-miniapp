/** Форма новой ссылки: что в ней по умолчанию, что ещё не заполнено, что уходит на сервер. */
import { opensMiniApp } from "./placement";
import type { AdLink, AdLinkInput, AdLocale, AdPlacement, AdTarget } from "./types";

export interface LinkForm {
  placement: AdPlacement;
  target: AdTarget;
  productId: string | null;
  productTitle: string;
  categoryId: string;
  categoryTitle: string;
  query: string;
  locale: AdLocale;
  /** Пусто — название соберётся само (`autoName`). */
  name: string;
}

export const EMPTY_FORM: LinkForm = {
  placement: "TIKTOK_PROMOTE",
  target: "PRODUCT",
  productId: null,
  productTitle: "",
  categoryId: "",
  categoryTitle: "",
  query: "",
  locale: "uk",
  name: "",
};

/** Смена места: Mini App не умеет открывать раздел и поиск — цель возвращается к товару. */
export function withPlacement(f: LinkForm, placement: AdPlacement): LinkForm {
  const unsupported = opensMiniApp(placement) && (f.target === "CATEGORY" || f.target === "SEARCH");
  return { ...f, placement, target: unsupported ? "PRODUCT" : f.target };
}

function targetName(f: LinkForm): string {
  switch (f.target) {
    case "PRODUCT":
      return f.productTitle;
    case "CATEGORY":
      return f.categoryTitle;
    case "SEARCH":
      return f.query.trim() && `Поиск «${f.query.trim()}»`;
    case "HOME":
      return "Главная";
  }
}

/** «Attack Shark X11, 27.12» — по нему рекламу узнают в отчёте. */
export function autoName(f: LinkForm, day: string): string {
  const what = targetName(f);
  return what ? `${what.slice(0, 90)}, ${day}` : "";
}

/** Чего не хватает; null — можно создавать. */
export function formProblem(f: LinkForm): string | null {
  if (f.target === "PRODUCT" && !f.productId) return "Выберите товар";
  if (f.target === "CATEGORY" && !f.categoryId) return "Выберите раздел";
  if (f.target === "SEARCH" && !f.query.trim()) return "Напишите, что искать";
  return null;
}

export function toInput(f: LinkForm, day: string, requestId: string): AdLinkInput {
  return {
    requestId,
    name: f.name.trim() || autoName(f, day),
    placement: f.placement,
    target: f.target,
    targetId: f.target === "PRODUCT" ? f.productId : f.target === "CATEGORY" ? f.categoryId : null,
    targetQuery: f.target === "SEARCH" ? f.query.trim() : null,
    locale: f.locale,
  };
}

/** «Ещё одна такая же»: та же цель для другого ролика, название новое. */
export function copyOf(l: AdLink): LinkForm {
  const gone = (l.target === "PRODUCT" || l.target === "CATEGORY") && !l.targetTitle;
  const id = gone ? null : l.targetId;
  return {
    ...EMPTY_FORM,
    placement: l.placement,
    target: l.target,
    productId: l.target === "PRODUCT" ? id : null,
    productTitle: l.target === "PRODUCT" ? (l.targetTitle ?? "") : "",
    categoryId: l.target === "CATEGORY" ? (id ?? "") : "",
    categoryTitle: l.target === "CATEGORY" ? (l.targetTitle ?? "") : "",
    query: l.targetQuery ?? "",
    locale: l.locale as AdLocale,
  };
}
