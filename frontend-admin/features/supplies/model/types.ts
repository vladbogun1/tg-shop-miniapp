/**
 * Типы «Поставок». Сервер отдаёт все поля всегда, но часть из них бывает `null`, а в схеме OpenAPI этого не видно —
 * здесь единственное место, где это сказано. Деньги `null` значит «скрыто без права «Финансы»» или «ещё не известно»:
 * различать по `SupplyView.finance`.
 */
import type { Schemas } from "@shop/core/api/schemas";

type Nullable<T, K extends keyof T> = Omit<T, K> & { [P in K]: T[P] | null };

export type SupplyPhase = Schemas["SupplyView"]["phase"];
export type SupplyStep = Schemas["SupplyView"]["nextAction"];
export type SupplyBlocker = Schemas["SupplyView"]["blockers"][number];
export type SupplyField = NonNullable<Schemas["EditCommand"]["field"]>;
export type SupplyFields = Partial<Record<SupplyField, string>>;
/** То, что прочитано со скрина и чем это подтверждено, — по полю документа или строки. */
export type SupplyProofs = Partial<Record<string, SupplyProof>>;
export type SupplyGroup = "ALL" | "WAITING" | "ON_THE_WAY" | "RECEIVED" | "OFF";

export type SupplySums = Nullable<Schemas["SupplySums"], "costUahMinor">;
export type SupplyShipment = Nullable<Schemas["SupplyShipment"], "eta" | "from" | "to" | "carrier" | "tracking" | "way">;
export type SupplyPlace = Schemas["SupplyPlace"];
export type SupplyPicture = Schemas["SupplyPicture"];
export type SupplyReadState = Nullable<Schemas["SupplyReadState"], "end">;
export type SupplyProof = Schemas["SupplyProof"];
export type SupplyShopCard = Nullable<Schemas["SupplyShopCard"], "variantId" | "variant" | "picture" | "compareAtMinor">;
export type SupplyPrice = Nullable<Schemas["SupplyPrice"], "unitMinor" | "grossMinor" | "netMinor" | "netUahMinor">;
export type SupplyAmount = Nullable<Schemas["SupplyAmount"], "belongs">;
export type SupplyBoxHead = Schemas["SupplyBoxHead"];

export type SupplyOrderMoney = Omit<Nullable<Schemas["SupplyOrderMoney"], "currency" | "rate" | "goodsMinor" | "chargesMinor" | "payableMinor">, "amounts"> & {
  amounts: SupplyAmount[];
};

export type SupplyPosition = Omit<
  Nullable<Schemas["SupplyPosition"], "title" | "titleRu" | "variant" | "variantRu" | "qty" | "fresh" | "cameFrom" | "wentTo">,
  "price" | "card" | "fit" | "near" | "proofs" | "fields"
> & {
  price: SupplyPrice | null;
  card: SupplyShopCard | null;
  fit: SupplyShopCard[];
  near: SupplyShopCard[];
  proofs: SupplyProofs;
  fields: SupplyFields;
};

export type SupplyOrder = Omit<Nullable<Schemas["SupplyOrder"], "sameAs">, "money" | "positions" | "fields" | "proofs" | "reading"> & {
  money: SupplyOrderMoney | null;
  positions: SupplyPosition[];
  fields: SupplyFields;
  proofs: SupplyProofs;
  reading: SupplyReadState | null;
};

export type SupplyCardLine = Nullable<Schemas["SupplyCardLine"], "variant">;
export type SupplyNewCard = Omit<
  Nullable<Schemas["SupplyNewCard"], "state" | "productId" | "job" | "error" | "notes" | "suggestedMinor">,
  "lines" | "values" | "offered" | "previous"
> & { lines: SupplyCardLine[]; values: SupplyFields; offered: SupplyFields; previous: SupplyFields };

export type SupplyAsk = Nullable<Schemas["SupplyAsk"], "field" | "reason" | "prompt" | "consequence">;

export type SupplyView = Omit<
  Nullable<Schemas["SupplyView"], "mergedInto" | "batchId" | "owner" | "preorder" | "restart">,
  "sums" | "orders" | "cards" | "questions" | "shipment" | "fields" | "rates" | "closings"
> & {
  closings: SupplyClosed[];
  sums: SupplySums;
  orders: SupplyOrder[];
  cards: SupplyNewCard[];
  questions: SupplyAsk[];
  shipment: SupplyShipment | null;
  fields: SupplyFields;
  rates: Partial<Record<string, string>>;
};

export type SupplyWait = Nullable<Schemas["SupplyWait"], "since">;
export type SupplyCostMark = Nullable<Schemas["SupplyCostMark"], "due">;
export type SupplyCard = Omit<Nullable<Schemas["SupplyCard"], "supplier" | "owner" | "nextAction">, "asks" | "sums" | "shipment" | "costs"> & {
  asks: SupplyWait | null;
  sums: SupplySums;
  shipment: SupplyShipment | null;
  costs: SupplyCostMark | null;
};
export type SupplyPage = {
  items: SupplyCard[];
  next: string | null;
  waiting: SupplyCard[] | null;
  tabs: Schemas["SupplyTabs"] | null;
};

export type SupplyCandidate = Omit<Schemas["SupplyCandidate"], "card"> & { card: SupplyShopCard };
export type SupplyMutation = Schemas["SupplyMutation"];
export type SupplyWord = Nullable<Schemas["SupplyWord"], "was" | "becomes">;
export type SupplyCostChange = Nullable<Schemas["SupplyCostChange"], "kind" | "amountMinor" | "currency" | "profitBefore" | "profitAfter">;
export type SupplyCorrected = Nullable<Schemas["SupplyCorrected"], "about" | "was" | "became" | "currency" | "profitBefore" | "profitAfter">;
export type SupplyCorrection = Schemas["SupplyCorrection"];
export type SupplyCorrectionKind = NonNullable<SupplyCorrection["kind"]>;
export type SupplyEntry = Omit<Nullable<Schemas["SupplyEntry"], "by" | "reason" | "note">, "said" | "costs" | "correction"> & {
  said: SupplyWord[];
  costs: SupplyCostChange | null;
  correction: SupplyCorrected | null;
};
export type SupplyHistoryPage = { items: SupplyEntry[]; next: string | null };
export type SupplyComparison = { differences: Nullable<Schemas["SupplyDifference"], "title" | "variant" | "field" | "was" | "becomes">[] };
export type SupplierCard = Nullable<Schemas["SupplierCard"], "note">;
export type SupplierEdit = Schemas["SupplierEdit"];
/** Товар магазина и сколько его заказать. */
export type SupplyWish = Required<Pick<Schemas["SupplyWish"], "productId" | "qty">> & Pick<Schemas["SupplyWish"], "variantId">;
/** Старый остаток: одинаковые товары с одной и той же закупкой (или без неё). */
export type SupplyOldGoods = Schemas["SupplyOldGoods"];
export type SupplyOldPrice = Schemas["SupplyOldPrice"];
export type SupplyOldPricesPreview = Schemas["SupplyOldPricesPreview"];
/** Картинка на сервере до создания поставки; у обычного файла `page` пуст. */
export type SupplyFile = Nullable<Schemas["FileDto"], "page">;

export type SupplySheetMark = Nullable<Schemas["SupplySheetMark"], "counted">;
export type SupplySheetRow = Omit<Nullable<Schemas["SupplySheetRow"], "title" | "variant" | "picture" | "counted" | "again">, "marks"> & { marks: SupplySheetMark[] };
export type SupplySheet = Omit<Schemas["SupplySheet"], "rows"> & { rows: SupplySheetRow[] };
export type SupplyCount = Nullable<Schemas["SupplyCount"], "title" | "counted" | "again">;
export type SupplyTransportRequest = Schemas["SupplyTransportRequest"];

export type SupplyPriceDecision = Nullable<Schemas["SupplyPriceDecision"], "way" | "by">;
export type SupplyReceiptPrice = Omit<Nullable<Schemas["SupplyReceiptPrice"], "compareAtMinor" | "suggestedMinor" | "unitMinor">, "decision"> & {
  decision: SupplyPriceDecision | null;
};
export type SupplyReceiptRow = Omit<Nullable<Schemas["SupplyReceiptRow"], "title" | "variant" | "picture" | "counted">, "price"> & { price: SupplyReceiptPrice | null };
export type SupplyReceiptPreview = Omit<Nullable<Schemas["SupplyReceiptPreview"], "token" | "expiresAt">, "rows"> & { rows: SupplyReceiptRow[] };
export type SupplyPriceChoice = Nullable<Schemas["SupplyPriceChoice"], "priceMinor">;

export type SupplyCorrectedRow = Nullable<Schemas["SupplyCorrectedRow"], "goods" | "title" | "variant" | "picture" | "purchaseBefore" | "purchaseAfter" | "unitBefore" | "unitAfter">;
export type SupplyCorrectedSale = Nullable<Schemas["SupplyCorrectedSale"], "profitBefore" | "profitAfter">;
export type SupplyCorrectionPreview = Omit<Nullable<Schemas["SupplyCorrectionPreview"], "token" | "was" | "became" | "profitBeforeMinor" | "profitAfterMinor">, "rows" | "sales" | "price"> & {
  rows: SupplyCorrectedRow[];
  sales: SupplyCorrectedSale[];
  price: SupplyReceiptPrice | null;
};
export type SupplyRegrouped = Schemas["SupplyRegrouped"];
/** Что перестали ждать: сколько штук каждой строки и почему. */
export type SupplyClosed = Nullable<Schemas["SupplyClosed"], "by" | "reason">;
export type SupplyCancelRow = Nullable<Schemas["SupplyCancelRow"], "title" | "variant" | "picture">;
export type SupplyCancelPreview = Omit<Schemas["SupplyCancelPreview"], "rows"> & { rows: SupplyCancelRow[] };
export type SupplyPreorderTerms = Schemas["SupplyPreorderTerms"];
export type SupplyPreorderRow = Nullable<Schemas["SupplyPreorderRow"], "title" | "variant" | "picture">;
export type SupplyPreorderPreview = Omit<Nullable<Schemas["SupplyPreorderPreview"], "token">, "rows"> & { rows: SupplyPreorderRow[] };
export type SupplySubscriber = Nullable<Schemas["SubscriberDto"], "name" | "username" | "variantId" | "variantName" | "position" | "holdUntil" | "closedAt" | "closeReason" | "orderId" | "orderNo">;
export type SupplyReassignRequest = Schemas["SupplyReassignRequest"];

export type SupplyPosted = Nullable<Schemas["SupplyPosted"], "title" | "variant" | "picture" | "compareAtAfterMinor">;
export type SupplyDecision = Nullable<Schemas["SupplyDecision"], "goods" | "title" | "variant" | "priceMinor" | "note" | "by">;
export type SupplyPutAside = Omit<Nullable<Schemas["SupplyPutAside"], "title" | "variant" | "picture" | "again">, "decisions"> & { decisions: SupplyDecision[] };
export type SupplyBoxResult = Omit<Nullable<Schemas["SupplyBoxResult"], "postedAt" | "postedBy">, "rows" | "putAside"> & {
  rows: SupplyPosted[];
  putAside: SupplyPutAside[];
};

export type SupplyCostExpense = Nullable<Schemas["SupplyCostExpense"], "rate" | "uahMinor" | "spentOn" | "note" | "by" | "method" | "used" | "compensates" | "documentId">;
export type SupplyCostFile = Schemas["SupplyCostFile"];
export type SupplyCostRow = Nullable<Schemas["SupplyCostRow"], "goods" | "title" | "variant" | "picture" | "weightG" | "purchaseMinor" | "unitBeforeMinor" | "unitAfterMinor">;
export type SupplyCostView = Omit<Nullable<Schemas["SupplyCostView"], "freightDue">, "expenses" | "rows"> & { expenses: SupplyCostExpense[]; rows: SupplyCostRow[] };
export type SupplyCostTerms = Schemas["SupplyCostTerms"];
export type SupplyCostCommand = Schemas["SupplyCostCommand"];
export type SupplyCostImpact = Nullable<Schemas["SupplyCostImpact"], "profitBeforeMinor" | "profitAfterMinor">;
export type SupplyCostPreview = Omit<Nullable<Schemas["SupplyCostPreview"], "token" | "method">, "rows" | "impact"> & { rows: SupplyCostRow[]; impact: SupplyCostImpact };
export type SupplySale = Nullable<Schemas["SupplySale"], "lineId" | "variant" | "unitMinor" | "profitMinor">;
export type SupplySoldLine = Nullable<Schemas["SupplySoldLine"], "unitMinor">;
export type SupplySalesView = Omit<Nullable<Schemas["SupplySalesView"], "profitMinor">, "sales" | "lines"> & { sales: SupplySale[]; lines: SupplySoldLine[] };

export type SupplyShelfPlan = Nullable<Schemas["SupplyShelfPlan"], "reason" | "by">;
export type SupplyShelfCard = Omit<Nullable<Schemas["SupplyShelfCard"], "picture">, "plan" | "refused"> & {
  plan: SupplyShelfPlan | null;
  refused: Partial<Record<ShelfAction, Schemas["SupplyShelfCard"]["refused"][string]>>;
};
export type ShelfAction = NonNullable<Schemas["SupplyShelfLook"]["action"]>;
export type SupplyShelfPreview = Omit<Nullable<Schemas["SupplyShelfPreview"], "token">, "cards"> & { cards: SupplyShelfCard[] };
export type SupplyShelfRequest = Schemas["SupplyShelfRequest"];

export type SupplyDayRate = Schemas["SupplyDayRate"];
export type NewLine = Schemas["ProcurementSupplyEditsNewLine"];
export type ReadingCommand = Schemas["ReadingCommand"];
export type AnswerCommand = Schemas["AnswerCommand"];
export type CardsCommand = Schemas["CardsCommand"];
