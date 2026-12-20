/** Ключи кэша фичи. Инвалидация — только по этим фабрикам. */
export const marketplaceKeys = {
  all: () => ["marketplace", "rozetka"] as const,
  account: () => ["marketplace", "rozetka", "account"] as const,
  items: (page: number) => ["marketplace", "rozetka", "items", page] as const,
  listings: () => ["marketplace", "rozetka", "listings"] as const,
  orders: (state: string | null) => ["marketplace", "rozetka", "orders", state ?? "all"] as const,
};
