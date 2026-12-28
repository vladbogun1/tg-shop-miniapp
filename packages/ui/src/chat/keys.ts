/** Ключи кэша react-query карточки товара в чате. */
export const chatProductKeys = {
  bySlug: (slug: string, lang: string) => ["chat", "product", slug, lang] as const,
};
