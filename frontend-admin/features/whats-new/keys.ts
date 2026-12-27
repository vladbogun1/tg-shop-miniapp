/** Ключи кэша фичи «Что нового». */
export const whatsNewKeys = {
  list: (limit: number) => ["whats-new", "list", limit] as const,
  unseen: () => ["whats-new", "unseen"] as const,
};
