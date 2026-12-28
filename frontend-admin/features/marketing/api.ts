import { apiDelete, apiGet, apiPatch, apiPost, apiPut } from "@/lib/http";
import { periodQuery, type AdPeriod } from "./model/period";
import type { AdLink, AdLinkInput, AdLinkPatch, AdMoneyReport, AdOrder, AdReport, AdSpendInput } from "./model/types";

const ROOT = "/api/admin/ads";

export const marketingApi = {
  links: () => apiGet<AdLink[]>(`${ROOT}/links`),
  create: (body: AdLinkInput) => apiPost<AdLink>(`${ROOT}/links`, body),
  update: (code: string, body: AdLinkPatch) => apiPatch<AdLink>(`${ROOT}/links/${code}`, body),
  report: (p: AdPeriod) => apiGet<AdReport>(`${ROOT}/report?${periodQuery(p)}`),
  orders: (code: string, p: AdPeriod) => apiGet<AdOrder[]>(`${ROOT}/links/${code}/orders?${periodQuery(p)}`),
  money: (p: AdPeriod) => apiGet<AdMoneyReport>(`${ROOT}/money?${periodQuery(p)}`),
  putSpend: (code: string, body: AdSpendInput) => apiPut<void>(`${ROOT}/money/${code}/spend`, body),
  removeSpend: (code: string, date: string) => apiDelete<void>(`${ROOT}/money/${code}/spend/${date}`),
};
