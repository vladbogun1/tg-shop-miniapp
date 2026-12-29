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

export type SupplyOrderMoney = Omit<Nullable<Schemas["SupplyOrderMoney"], "goodsMinor" | "chargesMinor" | "payableMinor">, "amounts"> & {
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
  Nullable<Schemas["SupplyView"], "mergedInto" | "batchId" | "owner" | "preorder">,
  "sums" | "orders" | "cards" | "questions" | "shipment" | "fields" | "rates"
> & {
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
export type SupplyCard = Omit<Nullable<Schemas["SupplyCard"], "supplier" | "owner">, "asks" | "sums" | "shipment" | "costs"> & {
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
export type SupplyHistoryPage = Nullable<Schemas["SupplyHistoryPage"], "next">;
export type SupplyComparison = { differences: Nullable<Schemas["SupplyDifference"], "title" | "variant" | "field" | "was" | "becomes">[] };
export type SupplierCard = Nullable<Schemas["SupplierCard"], "note">;
/** Картинка на сервере до создания поставки; у обычного файла `page` пуст. */
export type SupplyFile = Nullable<Schemas["FileDto"], "page">;

export type SupplyDayRate = Schemas["SupplyDayRate"];
export type NewLine = Schemas["ProcurementSupplyEditsNewLine"];
export type ReadingCommand = Schemas["ReadingCommand"];
export type AnswerCommand = Schemas["AnswerCommand"];
export type CardsCommand = Schemas["CardsCommand"];
