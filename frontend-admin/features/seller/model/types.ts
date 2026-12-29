import type { Schemas } from "@shop/core/api/schemas";

export type SellersOverview = Schemas["SellersResponse"];
export type SellerView = Schemas["SellerView"];
export type SellerOption = Schemas["SellerOption"];
export type SellerRule = SellersOverview["rule"];
export type SellerPlan = Schemas["PlanRequest"];
export type MovedOrders = Schemas["Moved"];
export type Cashier = Schemas["CashierView"];
export type CashierCheck = Schemas["CashierCheck"];
