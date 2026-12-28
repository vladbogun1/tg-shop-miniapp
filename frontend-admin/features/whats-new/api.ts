import type { Schemas } from "@shop/core/api/schemas";
import { apiGet, apiPost } from "@/lib/http";

const ROOT = "/api/admin/whats-new";

export const whatsNewApi = {
  list: (limit: number) => apiGet<Schemas["ReleaseNotesDto"]>(`${ROOT}?limit=${limit}`),
  unseen: () => apiGet<Schemas["UnseenReleasesDto"]>(`${ROOT}/unseen`),
  seen: (lastId: number) => apiPost<void>(`${ROOT}/seen`, { lastId }),
};
