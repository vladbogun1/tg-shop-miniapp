"use client";

/** Реклама в Mini App: движок — `@shop/customer/ads`; метка приходит в `startapp=ad_<код>` (shell/Providers). */
import { createAdTracker } from "@shop/customer/ads/tracker";
import { customerApi } from "@/lib/api";

export const ads = createAdTracker(customerApi.ads);
