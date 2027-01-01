/**
 * Ключи кэша заказов. Значения совпадают с прежними литералами: по ним инвалидируют и другие экраны
 * (отправка, «Внимание», поддержка), пока они не перешли на фабрики.
 */
export const orderKeys = {
  all: () => ["order"] as const,
  detail: (id: string | null) => ["order", id] as const,
  /** Из какой рекламы пришёл заказ. */
  adMark: (id: string | undefined) => ["order-ad", id] as const,
  /** E-mail и письма заказа без входа. */
  guest: (id: string) => ["order-guest", id] as const,
  audit: (id: string | null) => ["order-audit", id] as const,
  messages: (id: string | null) => ["messages", id] as const,
  /** До какого сообщения чаты прочитал текущий админ. */
  chatReads: () => ["messages-read"] as const,
  chatRead: (id: string | null) => ["messages-read", id] as const,
  board: () => ["board"] as const,
  table: () => ["orders-table"] as const,
  tableFilter: (search: string, period: unknown, status: unknown, page: number, sortBy: unknown, sortDir: unknown, archived: unknown) =>
    ["orders-table", search, period, status, page, sortBy, sortDir, archived] as const,
  dispatch: () => ["dispatch"] as const,
  inbox: () => ["admin", "inbox"] as const,
  mergeCandidates: (id?: string | null) => (id === undefined ? (["merge-candidates"] as const) : (["merge-candidates", id] as const)),
  giftLimit: (id: string | null) => ["gift-limit", id] as const,
  replyTemplates: () => ["reply-templates"] as const,
  replyTemplatesFor: (id: string | null) => ["reply-templates", "order", id] as const,
  /** Списки других фич, которые заказ обновляет. */
  products: () => ["products"] as const,
  productsActive: () => ["products", false] as const,
  metrics: () => ["metrics2"] as const,
  giftTiers: () => ["gift", "tiers"] as const,
  /** Заказы покупателя в его профиле (фича «Покупатели»). */
  userOrders: () => ["user-orders"] as const,
  /** Все «последние заказы» — сбрасываются после нового заказа. */
  lastOrderAll: () => ["new-order-last"] as const,
  /** Последний заказ покупателя — с ним открывается «Новый заказ» из профиля. */
  lastOrderOf: (tgId: number | null) => ["new-order-last", tgId] as const,
};
