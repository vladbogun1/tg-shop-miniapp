/**
 * API новых «Поставок» (/api/admin/supplies/*). Всё, что меняет поставку, несёт ключ команды и версию, от которой
 * человек принял решение; ими распоряжается полоса команд (`model/lane.ts`), сюда они приходят готовыми.
 */
import { apiDelete, apiGet, apiPatch, apiPost, uploadFile } from "@/lib/http";
import { apiOrigin } from "@/lib/origin";
import { getAccessToken } from "@/lib/session";
import { ApiError } from "@shop/core/errors";
import type { EditHead } from "./model/edit-queue";
import type {
  AnswerCommand,
  CardsCommand,
  NewLine,
  ReadingCommand,
  SupplierCard,
  SupplyCandidate,
  SupplyComparison,
  SupplyDayRate,
  SupplyField,
  SupplyFile,
  SupplyGroup,
  SupplyHistoryPage,
  SupplyMutation,
  SupplyPage,
  SupplyView,
} from "./model/types";

const BASE = "/api/admin/supplies";
const FILES = "/api/admin/ai/files";

const headers = (h: EditHead) => ({ "Idempotency-Key": h.key, "If-Match": String(h.version) });
const one = (id: string) => `${BASE}/${encodeURIComponent(id)}`;

function query(params: Record<string, string | number | null | undefined>): string {
  const q = new URLSearchParams();
  for (const [k, v] of Object.entries(params)) if (v !== null && v !== undefined && v !== "") q.set(k, String(v));
  const s = q.toString();
  return s ? `?${s}` : "";
}

/** Команда поставки: `POST /{id}/<что сделать>`. */
const command = (id: string, name: string, body: unknown, h: EditHead) => apiPost<SupplyMutation>(`${one(id)}/${name}`, body, headers(h));

export const suppliesApi = {
  list: (f: { q: string; group: SupplyGroup; supplier: number | null }, cursor: string | null) =>
    apiGet<SupplyPage>(`${BASE}${query({ ...f, group: f.group === "ALL" ? null : f.group, cursor })}`),
  one: (id: string) => apiGet<SupplyView>(one(id)),
  history: (id: string, cursor: string | null) => apiGet<SupplyHistoryPage>(`${one(id)}/history${query({ cursor })}`),
  comparison: (id: string, documentId: string) => apiGet<SupplyComparison>(`${one(id)}/documents/${documentId}/comparison`),
  candidates: (id: string, lineId: string, q: string) => apiGet<SupplyCandidate[]>(`${one(id)}/candidates${query({ lineId, q })}`),
  /** Курс НБУ на день заказа; без дня — на сегодня. */
  rate: (id: string, currency: string, date: string | null) => apiGet<SupplyDayRate>(`${one(id)}/rate${query({ currency, date })}`),
  suppliers: () => apiGet<SupplierCard[]>(`${BASE}/suppliers`),
  resolve: (from: { draftId?: string; batchId?: string }) => apiGet<{ id: string }>(`${BASE}/resolve${query(from)}`),

  create: (body: { fileIds: number[] } | { firstLine: NewLine }, key: string) => apiPost<SupplyMutation>(BASE, body, { "Idempotency-Key": key }),
  edit: (id: string, body: { field: SupplyField; targetId: string | null; value: string; expected: string }, h: EditHead) =>
    apiPatch<SupplyMutation>(one(id), body, headers(h)),
  answer: (id: string, body: AnswerCommand, h: EditHead) => command(id, "answers", body, h),
  /** Снова спросить отложенное («Не могу определить»). */
  askAgain: (id: string, h: EditHead) => command(id, "answers/again", undefined, h),
  undo: (id: string, eventId: string, h: EditHead) => command(id, "undo", { eventId: Number(eventId) }, h),
  bin: (id: string, action: "DELETE" | "RESTORE", h: EditHead) => command(id, "archive", { action }, h),
  addDocuments: (id: string, fileIds: number[], h: EditHead) => command(id, "documents", { fileIds }, h),
  addLine: (id: string, line: NewLine, h: EditHead) => command(id, "lines", line, h),
  read: (id: string, body: ReadingCommand, h: EditHead) => command(id, "reading", body, h),
  generateCards: (id: string, body: CardsCommand, h: EditHead) => command(id, "cards/generate", body, h),
  stopCards: (id: string, body: CardsCommand, h: EditHead) => command(id, "cards/stop", body, h),
  fix: (id: string, startBox: boolean, h: EditHead) => command(id, "fix", { startBox }, h),
  reopen: (id: string, reason: string, h: EditHead) => command(id, "reopen", { reason }, h),

  /** Один файл → его картинки (PDF даёт по картинке на страницу); `onProgress` — доля отправленного, 0…1. */
  upload: (file: File, onProgress?: (sent: number) => void) => uploadFile<SupplyFile[]>(FILES, file, onProgress),
  /** Загруженное, но ещё не ставшее поставкой: после перезагрузки страницы файлы на месте. */
  waitingFiles: () => apiGet<SupplyFile[]>(FILES),
  removeFile: (id: number) => apiDelete<void>(`${FILES}/${id}`),
  fileContent: (id: number) => picture(`${FILES}/${id}/content`),
  /** Оригинал скрина: только с правом «Финансы» (на нём закупочные цены). */
  original: (id: string, documentId: string, fileId: string, size: number) => picture(`${one(id)}/documents/${documentId}/image/${fileId}?size=${size}`),
};

/** Картинка отдаётся только с токеном, поэтому blob, а не ссылка. */
async function picture(path: string): Promise<Blob> {
  const res = await fetch(`${apiOrigin}${path}`, { headers: { Authorization: `Bearer ${getAccessToken() ?? ""}` }, credentials: "include" });
  if (!res.ok) throw new ApiError(res.status === 404 || res.status === 409 ? "Оригинал скрина не сохранился" : "Скрин не открылся", res.status);
  return res.blob();
}
