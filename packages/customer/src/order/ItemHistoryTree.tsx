"use client";

/** Ветки под товаром заказа и блок «Прибрано із замовлення» — одинаковы на сайте и в Mini App. */
import type { LooseT } from "@shop/core/i18n";
import type { OrderDetail } from "@shop/core/types";
import { Branch, BranchList, Was } from "@shop/ui/branch";
import type { ReactNode } from "react";
import { goneEntries, lineHistory, type HistoryEntry, type ReturnedLine } from "./item-history";

export interface HistoryKit {
  t: LooseT;
  money: (minor: number) => string;
  image: (src: string | null, alt: string) => ReactNode;
  /** Ссылка на другой заказ покупателя (объединение, обмен). */
  orderLink: (id: string) => ReactNode;
}

type Item = OrderDetail["items"][number];

function goodsName(e: HistoryEntry): string {
  const name = e.variantName ? `${e.title} (${e.variantName})` : (e.title ?? "");
  return e.quantity > 1 ? `${name} × ${e.quantity}` : name;
}

/** Товар, которого в заказе больше нет: фото, зачёркнутые название и цена. */
function GoneGoods({ e, kit, tag, note }: { e: HistoryEntry; kit: HistoryKit; tag?: string; note?: string }) {
  const reason = e.reason ? kit.t(`order.history.reason.${e.reason}`) : undefined;
  const price = e.gift ? 0 : e.priceMinor == null ? null : e.priceMinor * e.quantity;
  return (
    <Branch
      picture={kit.image(e.imageUrl, "")}
      tag={tag}
      text={<Was>{goodsName(e)}</Was>}
      note={note ?? reason}
      side={price != null && <Was>{kit.money(price)}</Was>}
    />
  );
}

function EntryBranch({ e, item, kit }: { e: HistoryEntry; item: Item; kit: HistoryKit }) {
  const { t } = kit;
  switch (e.kind) {
    case "REPLACED":
      return <GoneGoods e={e} kit={kit} tag={t("order.history.instead")} />;
    case "ADDED":
      return <Branch picture="+" tag={t("order.history.added")} />;
    case "QUANTITY":
      return (
        <Branch
          picture="×"
          tag={t("order.history.quantity")}
          text={
            <>
              <Was>{e.fromQuantity}</Was> → {item.quantity}
            </>
          }
          note={e.reason ? t(`order.history.reason.${e.reason}`) : undefined}
        />
      );
    case "MERGED_IN":
      return (
        <Branch
          picture="+"
          tag={t("order.history.from")}
          text={e.fromOrderId && kit.orderLink(e.fromOrderId)}
          note={t("order.history.oneParcel")}
        />
      );
    default:
      return null;
  }
}

function ReturnBranch({ r, item, kit }: { r: ReturnedLine; item: Item; kit: HistoryKit }) {
  const { t } = kit;
  const units = t("order.history.units", { n: r.quantity, total: item.quantity });
  if (r.newOrderId) {
    return (
      <Branch
        picture="⇄"
        tone="warn"
        tag={t("order.history.exchange")}
        text={units}
        note={
          <>
            {t("order.history.exchangeOrder")} {kit.orderLink(r.newOrderId)}
          </>
        }
      />
    );
  }
  return (
    <Branch
      picture="↩"
      tone="warn"
      tag={t("order.history.returned")}
      text={units}
      note={r.refunded ? t("order.history.refunded") : undefined}
    />
  );
}

export function ItemBranches({ order, item, kit }: { order: OrderDetail; item: Item; kit: HistoryKit }) {
  const { entries, returns } = lineHistory(order, item.id);
  if (entries.length + returns.length === 0) return null;
  return (
    <BranchList>
      {entries.map((e, i) => (
        <EntryBranch key={`e${i}`} e={e} item={item} kit={kit} />
      ))}
      {returns.map((r, i) => (
        <ReturnBranch key={`r${i}`} r={r} item={item} kit={kit} />
      ))}
    </BranchList>
  );
}

export function GoneItems({ order, kit }: { order: OrderDetail; kit: HistoryKit }) {
  const gone = goneEntries(order);
  if (gone.length === 0) return null;
  const { t } = kit;
  return (
    <div className="mt-3 border-t border-dashed border-[var(--line-strong)] pt-3">
      <p className="mb-1 text-[13px] font-semibold text-[var(--muted)]">{t("order.history.gone", { n: gone.length })}</p>
      <BranchList flat>
        {gone.map((e, i) => {
          const prize = e.kind === "PRIZE_SWAPPED";
          return (
            <GoneGoods
              key={i}
              e={e}
              kit={kit}
              tag={prize ? t("order.history.prize") : undefined}
              note={prize ? t("order.history.prizeSwapped") : undefined}
            />
          );
        })}
      </BranchList>
    </div>
  );
}

/** «Сховати зміни» / «Показати зміни» в шапке карточки. */
export function HistoryToggle({ open, onToggle, t }: { open: boolean; onToggle: () => void; t: LooseT }) {
  return (
    <button
      type="button"
      aria-expanded={open}
      onClick={onToggle}
      className="-my-3 min-h-11 shrink-0 text-right text-[13px] font-semibold text-[var(--accent-hi)]"
    >
      {t(open ? "order.history.hide" : "order.history.show")}
    </button>
  );
}
