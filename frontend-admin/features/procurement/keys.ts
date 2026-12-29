const PREORDERS = ["preorders"] as const;
const COSTING = ["costing"] as const;

/**
 * Ключи кэша очереди (`preorders`) и себестоимости (`costing`). Корни общие: запись в любом месте
 * сбрасывает всё под ними, в том числе «ждут» в списке товаров и маржу в метриках.
 */
export const procurementKeys = {
  preordersRoot: () => PREORDERS,
  productSubs: (productId: string) => [...PREORDERS, "product-subs", productId] as const,
  demand: () => [...PREORDERS, "demand"] as const,

  costingRoot: () => COSTING,
  access: () => [...COSTING, "access"] as const,
  product: (productId: string) => [...COSTING, "product", productId] as const,
  order: (orderId: string) => [...COSTING, "order", orderId] as const,
  /** Корень отчёта по марже (его держит `analyticsKeys.margin`). */
  report: () => [...COSTING, "report"] as const,
};
