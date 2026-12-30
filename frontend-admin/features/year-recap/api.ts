import type { Schemas } from "@shop/core/api/schemas";
import { apiGet } from "@/lib/http";

const ROOT = "/api/admin/year-recap";

export const yearRecapApi = {
  status: (year: number) => apiGet<Schemas["RecapStatusDto"]>(`${ROOT}/${year}`),
  page: (year: number) => apiGet<Schemas["RecapPageDto"]>(`${ROOT}/${year}/page`),
};
