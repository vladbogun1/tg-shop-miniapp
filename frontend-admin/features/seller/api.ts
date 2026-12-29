/** Эндпоинты ФОПов: обороты и правило, касса каждого, передача заказов. */
import { apiGet, apiPost, apiPut } from "@/lib/http";
import type { Cashier, CashierCheck, MovedOrders, SellerOption, SellerPlan, SellerRule, SellersOverview } from "./model/types";

export const sellerApi = {
  overview: () => apiGet<SellersOverview>("/api/admin/sellers"),
  /** Только названия: для карточки заказа, без доступа к финансам. */
  options: () => apiGet<SellerOption[]>("/api/admin/sellers/options"),
  setRule: (rule: SellerRule, reserveMinor: number) => apiPut<SellersOverview>("/api/admin/sellers/rule", { rule, reserveMinor }),
  setPlan: (id: string, plan: SellerPlan) => apiPut<SellersOverview>(`/api/admin/sellers/${id}/plan`, plan),
  /** Передать один заказ (карточка заказа перечитывается сама). */
  changeOrder: (orderId: string, sellerId: string) => apiPost<unknown>(`/api/admin/orders/${orderId}/seller`, { sellerId }),
  moveOrders: (fromSellerId: string, toSellerId: string) => apiPost<MovedOrders>("/api/admin/orders/seller-move", { fromSellerId, toSellerId }),
};

export const cashierApi = {
  list: () => apiGet<Cashier[]>("/api/admin/cashiers"),
  check: (sellerId: string) => apiPost<CashierCheck>(`/api/admin/cashiers/${sellerId}/check`),
  setToken: (sellerId: string, token: string, code: string) => apiPut<Cashier[]>(`/api/admin/cashiers/${sellerId}/token`, { token, code }),
  erase: (sellerId: string, code: string) => apiPost<Cashier[]>(`/api/admin/cashiers/${sellerId}/erase`, { code }),
  setTaxCodes: (sellerId: string, taxCodes: string) => apiPut<Cashier[]>(`/api/admin/cashiers/${sellerId}/tax-codes`, { taxCodes }),
};
