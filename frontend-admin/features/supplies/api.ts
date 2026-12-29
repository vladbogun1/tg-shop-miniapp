/**
 * API новых «Поставок» (/api/admin/supplies/*). Всё, что меняет поставку, несёт ключ команды и версию, от которой
 * человек принял решение; ими распоряжается полоса команд (`model/lane.ts`), сюда они приходят готовыми.
 */
import { apiDelete, apiGet, apiPatch, apiPost, uploadFile } from "@/lib/http";
import { apiOrigin } from "@/lib/origin";
import { getAccessToken } from "@/lib/session";
import { ApiError } from "@shop/core/errors";
import type { SupplyResolution } from "./model/issue";
import type { EditHead } from "./model/edit-queue";
import type {
  AnswerCommand,
  CardsCommand,
  NewLine,
  ReadingCommand,
  SupplierCard,
  SupplierEdit,
  SupplyCandidate,
  SupplyBoxResult,
  SupplyCancelPreview,
  ShelfAction,
  SupplyComparison,
  SupplyCorrection,
  SupplyCorrectionPreview,
  SupplyCostCommand,
  SupplyCostPreview,
  SupplyCostView,
  SupplyCount,
  SupplyDayRate,
  SupplyField,
  SupplyFile,
  SupplyGroup,
  SupplyHistoryPage,
  SupplyMutation,
  SupplyOldGoods,
  SupplyOldPrice,
  SupplyOldPricesPreview,
  SupplyPage,
  SupplyPreorderPreview,
  SupplyPreorderTerms,
  SupplyPriceChoice,
  SupplyReassignRequest,
  SupplyReceiptPreview,
  SupplyRegrouped,
  SupplySalesView,
  SupplySheet,
  SupplyShelfCard,
  SupplyShelfPreview,
  SupplyShelfRequest,
  SupplySubscriber,
  SupplyTransportRequest,
  SupplyView,
  SupplyWish,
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
/** Команда, которая меняет сразу две поставки. */
const regroup = (id: string, name: string, body: unknown, h: EditHead) => apiPost<SupplyRegrouped>(`${one(id)}/${name}`, body, headers(h));

export const suppliesApi = {
  list: (f: { q: string; group: SupplyGroup; supplier: number | null }, cursor: string | null) =>
    apiGet<SupplyPage>(`${BASE}${query({ ...f, group: f.group === "ALL" ? null : f.group, cursor })}`),
  /** Таблица для Excel по тем же фильтрам: строка на каждый товар. */
  table: (f: { q: string; group: SupplyGroup; supplier: number | null }) => download(`${BASE}/export${query({ ...f, group: f.group === "ALL" ? null : f.group })}`, "Таблица не скачалась. Попробуйте ещё раз"),
  one: (id: string) => apiGet<SupplyView>(one(id)),
  history: (id: string, cursor: string | null) => apiGet<SupplyHistoryPage>(`${one(id)}/history${query({ cursor })}`),
  comparison: (id: string, documentId: string) => apiGet<SupplyComparison>(`${one(id)}/documents/${documentId}/comparison`),
  candidates: (id: string, lineId: string | null, q: string) => apiGet<SupplyCandidate[]>(`${one(id)}/candidates${query({ lineId, q })}`),
  /** Курс НБУ на день заказа; без дня — на сегодня. */
  rate: (id: string, currency: string, date: string | null) => apiGet<SupplyDayRate>(`${one(id)}/rate${query({ currency, date })}`),
  suppliers: () => apiGet<SupplierCard[]>(`${BASE}/suppliers`),
  supplierBook: (archived: boolean) => apiGet<SupplierCard[]>(`${BASE}/suppliers${query({ archived: archived ? "true" : null })}`),
  addSupplier: (body: { name: string; note?: string }, key: string) => apiPost<SupplierCard>(`${BASE}/suppliers`, body, { "Idempotency-Key": key }),
  changeSupplier: (id: string, body: SupplierEdit, key: string) => apiPatch<SupplierCard>(`${BASE}/suppliers/${id}`, body, { "Idempotency-Key": key }),
  oldStock: () => apiGet<SupplyOldGoods[]>(`${BASE}/opening`),
  previewOldPrices: (prices: SupplyOldPrice[]) => apiPost<SupplyOldPricesPreview>(`${BASE}/opening/preview`, { prices }),
  writeOldPrices: (body: { prices: SupplyOldPrice[]; reason?: string; token: string }, key: string) => apiPost<unknown>(`${BASE}/opening/apply`, body, { "Idempotency-Key": key }),
  resolve: (from: { draftId?: string; batchId?: string }) => apiGet<{ id: string }>(`${BASE}/resolve${query(from)}`),

  create: (body: { fileIds: number[] } | { firstLine: NewLine }, key: string) => apiPost<SupplyMutation>(BASE, body, { "Idempotency-Key": key }),
  createWithGoods: (goods: SupplyWish[], key: string) => apiPost<SupplyMutation>(`${BASE}/goods`, { goods }, { "Idempotency-Key": key }),
  copy: (id: string, key: string) => apiPost<SupplyMutation>(`${one(id)}/copy`, undefined, { "Idempotency-Key": key }),
  edit: (id: string, body: { field: SupplyField; targetId: string | null; value: string; expected: string }, h: EditHead) =>
    apiPatch<SupplyMutation>(one(id), body, headers(h)),
  answer: (id: string, body: AnswerCommand, h: EditHead) => command(id, "answers", body, h),
  /** Снова спросить отложенное («Не могу определить»). */
  askAgain: (id: string, h: EditHead) => command(id, "answers/again", undefined, h),
  /** Снять все ответы, правки и вписанные строки; прочитанное со скринов остаётся. */
  restart: (id: string, h: EditHead) => command(id, "restart", undefined, h),
  /** Вернуть сверку, которая была до «Начать заново». */
  formerCheck: (id: string, h: EditHead) => command(id, "restart/undo", undefined, h),
  undo: (id: string, eventId: string, h: EditHead) => command(id, "undo", { eventId: Number(eventId) }, h),
  bin: (id: string, action: "DELETE" | "RESTORE", h: EditHead) => command(id, "archive", { action }, h),
  addDocuments: (id: string, fileIds: number[], h: EditHead) => command(id, "documents", { fileIds }, h),
  addLine: (id: string, line: NewLine, h: EditHead) => command(id, "lines", line, h),
  read: (id: string, body: ReadingCommand, h: EditHead) => command(id, "reading", body, h),
  generateCards: (id: string, body: CardsCommand, h: EditHead) => command(id, "cards/generate", body, h),
  stopCards: (id: string, body: CardsCommand, h: EditHead) => command(id, "cards/stop", body, h),
  fix: (id: string, startBox: boolean, h: EditHead) => command(id, "fix", { startBox }, h),
  reopen: (id: string, reason: string, h: EditHead) => command(id, "reopen", { reason }, h),

  /** Что не приедет: пустой список — всё, что ещё ждём. */
  previewCancel: (id: string, lineIds: readonly string[]) => apiPost<SupplyCancelPreview>(`${one(id)}/cancel/preview`, { lineIds: lineIds.map(Number) }),
  cancel: (id: string, body: { lineIds: string[]; queue: "KEEP" | "CLOSE" | null; lost: boolean; reason: string; token: string }, h: EditHead) =>
    command(id, "cancel", { ...body, lineIds: body.lineIds.map(Number) }, h),
  undoCancel: (id: string, closing: number | null, h: EditHead) => command(id, "cancel/undo", { closing }, h),
  /** Без цели для строк откроется новая поставка. */
  transfer: (id: string, body: { targetId: string | null; targetVersion: number | null; lineIds: string[] }, h: EditHead) =>
    regroup(id, "transfer", { ...body, targetId: body.targetId === null ? null : Number(body.targetId), lineIds: body.lineIds.map(Number) }, h),
  undoTransfer: (id: string, body: { sourceId: string; sourceVersion: number; lineIds: string[] }, h: EditHead) =>
    regroup(id, "transfer/undo", { ...body, sourceId: Number(body.sourceId), lineIds: body.lineIds.map(Number) }, h),
  /** `others` — номер и прочитанная версия каждой поставки, которая войдёт в эту. */
  merge: (id: string, others: Record<string, number>, h: EditHead) => regroup(id, "merge", { others }, h),
  undoMerge: (id: string, merged: string, version: number, h: EditHead) => regroup(id, "merge/undo", { mergedId: Number(merged), mergedVersion: version }, h),
  split: (id: string, lineId: string, parts: number[], h: EditHead) => command(id, `lines/${lineId}/split`, { parts }, h),
  join: (id: string, lineId: string, h: EditHead) => command(id, `lines/${lineId}/join`, undefined, h),
  previewPreorder: (id: string, terms: SupplyPreorderTerms) => apiPost<SupplyPreorderPreview>(`${one(id)}/preorder/preview`, terms),
  preorder: (id: string, terms: SupplyPreorderTerms, token: string, h: EditHead) => command(id, "preorder", { terms, token }, h),
  queue: (id: string) => apiGet<SupplySubscriber[]>(`${one(id)}/queue`),
  removeFromQueue: (id: string, place: number, reason: string, h: EditHead) => command(id, `queue/${place}/remove`, { reason }, h),

  transport: (id: string, body: SupplyTransportRequest, h: EditHead) => command(id, "transport", body, h),
  /** Открыть коробку; `receivedAt` пусто — приехала сейчас. Если одна уже считается, останется она. */
  openBox: (id: string, receivedAt: string | null, h: EditHead) => command(id, "boxes", { receivedAt }, h),
  sheet: (id: string, box: string) => apiGet<SupplySheet>(`${one(id)}/boxes/${box}`),
  boxResult: (id: string, box: string) => apiGet<SupplyBoxResult>(`${one(id)}/boxes/${box}/result`),
  count: (id: string, box: string, body: SupplyCount, h: EditHead) => command(id, `boxes/${box}/count`, body, h),
  /** Что сделает приход; ничего не меняет. `finished` — в коробке больше ничего нет. */
  receipt: (id: string, box: string, finishedBox: boolean) => apiPost<SupplyReceiptPreview>(`${one(id)}/boxes/${box}/compare`, { finishedBox }),
  price: (id: string, box: string, body: SupplyPriceChoice, h: EditHead) => command(id, `boxes/${box}/price`, body, h),
  post: (id: string, box: string, body: { token: string; finishedBox: boolean }, h: EditHead) => command(id, `boxes/${box}/post`, body, h),
  /** Снять со склада всю принятую коробку. */
  reverseBox: (id: string, box: string, reason: string, h: EditHead) => command(id, `boxes/${box}/reverse`, { reason }, h),
  dropBox: (id: string, box: string, reason: string, h: EditHead) => command(id, `boxes/${box}/void`, { reason }, h),

  /** Что сделает решение об отложенной вещи; у решений без склада подписи нет. */
  previewResolution: (id: string, body: SupplyResolution) => apiPost<SupplyReceiptPreview>(`${one(id)}/discrepancies/preview`, body),
  resolveIssue: (id: string, body: { resolution: SupplyResolution; price: SupplyPriceChoice | null; token: string | null }, h: EditHead) => command(id, "discrepancies/resolve", body, h),
  undoIssue: (id: string, body: { box: number; decision: number; reason: string }, h: EditHead) => command(id, "discrepancies/undo", body, h),

  /** Закупка и расходы; только с правом «Финансы», как и продажи. */
  costs: (id: string) => apiGet<SupplyCostView>(`${one(id)}/money`),
  sales: (id: string) => apiGet<SupplySalesView>(`${one(id)}/sales`),
  previewCosts: (id: string, body: SupplyCostCommand) => apiPost<SupplyCostPreview>(`${one(id)}/costs/preview`, body),
  applyCosts: (id: string, body: { command: SupplyCostCommand; token: string | null }, h: EditHead) => command(id, "costs", body, h),
  addPaper: (id: string, expense: string, file: File, h: EditHead) => uploadFile<SupplyMutation>(`${one(id)}/expenses/${expense}/files`, file, undefined, headers(h)),
  removePaper: (id: string, expense: string, file: string, h: EditHead) => apiDelete<SupplyMutation>(`${one(id)}/expenses/${expense}/files/${file}`, headers(h)),
  paper: (id: string, expense: string, file: string) => download(`${one(id)}/expenses/${expense}/files/${file}`, "Документ не открылся"),

  /** «Исправить» принятое: что изменится и сама правка. */
  previewCorrection: (id: string, body: SupplyCorrection) => apiPost<SupplyCorrectionPreview>(`${one(id)}/corrections/preview`, body),
  correct: (id: string, body: { correction: SupplyCorrection; token: string | null }, h: EditHead) => command(id, "corrections", body, h),
  /** Строка куплена с другой поставкой: переезжает вместе с приходом, закупкой и продажами. */
  previewReassign: (id: string, lineId: string, targetId: string) => apiPost<SupplyCorrectionPreview>(`${one(id)}/corrections/supply/preview`, { lineId: Number(lineId), targetId: Number(targetId) }),
  reassign: async (id: string, body: SupplyReassignRequest, h: EditHead): Promise<SupplyMutation> => (await apiPost<SupplyRegrouped>(`${one(id)}/corrections/supply`, body, headers(h))).supply,

  /** Видят ли покупатели товары поставки. */
  shelf: (id: string) => apiGet<SupplyShelfCard[]>(`${one(id)}/cards/shelf`),
  previewShelf: (id: string, productIds: string[], action: ShelfAction) => apiPost<SupplyShelfPreview>(`${one(id)}/cards/preview`, { productIds, action }),
  applyShelf: (id: string, body: SupplyShelfRequest, h: EditHead) => command(id, "cards/apply", body, h),

  /** Один файл → его картинки (PDF даёт по картинке на страницу); `onProgress` — доля отправленного, 0…1. */
  upload: (file: File, onProgress?: (sent: number) => void) => uploadFile<SupplyFile[]>(FILES, file, onProgress),
  /** Загруженное, но ещё не ставшее поставкой: после перезагрузки страницы файлы на месте. */
  waitingFiles: () => apiGet<SupplyFile[]>(FILES),
  removeFile: (id: number) => apiDelete<void>(`${FILES}/${id}`),
  fileContent: (id: number) => download(`${FILES}/${id}/content`),
  /** Оригинал скрина: только с правом «Финансы» (на нём закупочные цены). */
  original: (id: string, documentId: string, fileId: string, size: number) => download(`${one(id)}/documents/${documentId}/image/${fileId}?size=${size}`),
};

/** Файл отдаётся только с токеном, поэтому blob, а не ссылка. */
async function download(path: string, failed?: string): Promise<Blob> {
  const res = await fetch(`${apiOrigin}${path}`, { headers: { Authorization: `Bearer ${getAccessToken() ?? ""}` }, credentials: "include" });
  if (!res.ok) throw new ApiError(failed ?? (res.status === 404 || res.status === 409 ? "Оригинал скрина не сохранился" : "Скрин не открылся"), res.status);
  return res.blob();
}
