"use client";

/**
 * How the order screen reaches its order: whose endpoints it calls and at which address it lives.
 *
 * The page, the payment block and the chat are one screen for two kinds of customer. The signed-in one
 * (the default) goes through /api/me and /account/orders; a guest opens a single order through
 * /api/guest/orders and /o/<id> (features/guest-order). Components ask here instead of importing `api`.
 */
import { orderPath } from "./order-paths";
import { createContext, useContext } from "react";
import type { OrderApi } from "@shop/customer/order/api";
import { orderApi } from "./api";

export interface OrderAccess {
  api: OrderApi;
  /** Site path of the order page, without the locale prefix. */
  page: (id: string) => string;
  /** Ordered without signing in: no account pages, reviews, gifts or socket. */
  guest: boolean;
}

const SIGNED_IN: OrderAccess = { api: orderApi, page: orderPath, guest: false };

const OrderAccessContext = createContext<OrderAccess>(SIGNED_IN);

export const OrderAccessProvider = OrderAccessContext.Provider;

export function useOrderAccess(): OrderAccess {
  return useContext(OrderAccessContext);
}
