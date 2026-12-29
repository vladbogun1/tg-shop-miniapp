/** Ключи кэша ФОПов. */
export const sellerKeys = {
  all: () => ["sellers"] as const,
  overview: () => ["sellers", "overview"] as const,
  options: () => ["sellers", "options"] as const,
  cashiers: () => ["sellers", "cashiers"] as const,
};
