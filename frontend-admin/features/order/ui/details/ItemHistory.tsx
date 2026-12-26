"use client";

/** Ветки под позицией (что было вместо, возвраты, откуда пришла) и блок «Убрано из заказа». */
import { Branch, BranchList, Was } from "@shop/ui/branch";
import { lineDone } from "@/features/returns";
import { Image } from "@/lib/image";
import { money } from "@/lib/money";
import type { AdminOrderDetail } from "../../api";
import { changeNote, entriesOf, goneGroups, goodsName, returnsOf, signed, type HistoryEntry, type LineReturn, type OrderItem } from "../../model/item-history";
import { OrderLink } from "./section";
import type { DetailHandlers } from "./types";

/** Прежний товар: фото, зачёркнутые название и цена, причина и кто. */
function WasGoods({ e, currency, tag }: { e: HistoryEntry; currency: string; tag?: string }) {
  const price = e.gift ? 0 : e.priceMinor == null ? null : e.priceMinor * e.quantity;
  return (
    <Branch
      picture={e.title ? <Image src={e.imageUrl ?? undefined} alt="" size={80} className="h-full w-full opacity-80" /> : "?"}
      tag={tag}
      text={e.title ? <Was>{goodsName(e)}</Was> : <span className="text-[var(--text-muted)]">Название не сохранилось</span>}
      note={changeNote(e)}
      side={price != null && <Was>{money(price, currency)}</Was>}
    />
  );
}

function EntryBranch({ e, first, it, currency, h }: { e: HistoryEntry; first: boolean; it: OrderItem; currency: string; h: DetailHandlers }) {
  switch (e.kind) {
    case "REPLACED":
      return <WasGoods e={e} currency={currency} tag={first ? "Вместо:" : "До этого:"} />;
    case "ADDED":
      return <Branch picture="+" tag="Добавлено" text="после оформления" note={changeNote(e)} />;
    case "QUANTITY":
      return (
        <Branch
          picture="×"
          tag="Количество"
          text={
            <>
              <Was>{e.fromQuantity}</Was> → {it.quantity}
            </>
          }
          note={changeNote(e)}
        />
      );
    case "VARIANT":
      return (
        <Branch
          picture="⇄"
          tag="Вариант"
          text={
            <>
              <Was>{e.variantName}</Was> → {it.variantName}
            </>
          }
          note={changeNote(e)}
        />
      );
    case "MERGED_IN":
      return (
        <Branch
          picture="+"
          tag="Из заказа"
          text={e.fromOrderId && <OrderLink id={e.fromOrderId} onOpen={h.onOpenOrder} />}
          note={`объединил ${changeNote(e)}`}
          side={e.fromQuantity > 0 && `+${e.quantity - e.fromQuantity} шт.`}
        />
      );
    default:
      return null;
  }
}

function ReturnBranch({ r, it, currency, h }: { r: LineReturn; it: OrderItem; currency: string; h: DetailHandlers }) {
  const { record, line } = r;
  const units = `${line.quantity} из ${it.quantity}`;
  const note = `${lineDone(line)} · ${signed(record.adminName, record.createdAt)}`;
  if (record.kind === "EXCHANGE") {
    return (
      <Branch
        picture="⇄"
        tone="warn"
        tag="Обмен"
        text={
          <>
            {units}
            {record.newOrderId && (
              <>
                , взамен заказ <OrderLink id={record.newOrderId} onOpen={h.onOpenOrder} />
              </>
            )}
          </>
        }
        note={note}
      />
    );
  }
  // Сумма записи — на все её строки: у одной строки показываем, только если она в записи одна.
  const refunded = record.refundMinor + record.monoRefundMinor;
  return (
    <Branch
      picture="↩"
      tone="warn"
      tag="Возврат"
      text={units}
      note={note}
      side={refunded > 0 && record.lines.length === 1 && `−${money(refunded, currency)}`}
    />
  );
}

export function ItemBranches({ it, order, h }: { it: OrderItem; order: AdminOrderDetail; h: DetailHandlers }) {
  const entries = entriesOf(order, it.id);
  const returns = returnsOf(order, it.id);
  if (entries.length + returns.length === 0) return null;
  return (
    <BranchList>
      {entries.map((e, i) => (
        <EntryBranch key={`e${i}`} e={e} first={i === 0} it={it} currency={order.currency} h={h} />
      ))}
      {returns.map((r, i) => (
        <ReturnBranch key={`r${i}`} r={r} it={it} currency={order.currency} h={h} />
      ))}
    </BranchList>
  );
}

export function GoneItems({ order }: { order: AdminOrderDetail }) {
  const gone = goneGroups(order);
  if (gone.length === 0) return null;
  return (
    <div className="mt-3 border-t border-dashed border-[var(--line-strong)] pt-3">
      <p className="mb-1 text-[13px] font-semibold text-[var(--text-muted)]">Убрано из заказа: {gone.length}</p>
      <BranchList flat>
        {gone.flatMap((entries, g) =>
          entries.map((e, i) => (
            <WasGoods
              key={`${g}-${i}`}
              e={e}
              currency={order.currency}
              tag={i > 0 ? "До этого:" : e.kind === "PRIZE_SWAPPED" ? "Приз кейса, выбран промокод:" : undefined}
            />
          )),
        )}
      </BranchList>
    </div>
  );
}
