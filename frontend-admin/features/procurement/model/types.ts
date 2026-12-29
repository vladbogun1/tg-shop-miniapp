import type { Schemas } from "@shop/core/api/schemas";

/** Ответы очереди и себестоимости — из OpenAPI. */
export type SubStatus = Schemas["SubscriberDto"]["status"];
export type Subscriber = Schemas["SubscriberDto"];
/** «Чего ждут». `productPeople` — разных людей на любой вариант товара. */
export type Demand = Schemas["DemandDto"];
export type ReleaseResult = Schemas["ReleaseResult"];

export type Lot = Schemas["LotDto"];
export type ProductCost = Schemas["ProductCostDto"];
export type Reconcile = Schemas["ReconcileDto"];
export type OrderProfit = Schemas["OrderProfitDto"];
