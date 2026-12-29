"use client";

/** Товар глазами покупателя и одно решение: показать на сайте или нет. */
import { useQueryClient } from "@tanstack/react-query";
import { Pencil } from "lucide-react";
import { useState } from "react";
import { QueryState } from "@/components/ui/QueryState";
import { invalidateProductDerived, ProductModal, useProductsByIds, type AdminProduct } from "@/features/product";
import { errorMessage } from "@shop/core/errors";
import { Button } from "@shop/ui/admin-button";
import { Modal } from "@shop/ui/overlay";
import { toast } from "@shop/ui/toast";
import { supplyKeys } from "../../keys";
import { LACK, LACK_STEP } from "../../model/shelf";
import type { ShelfAction, SupplyShelfCard } from "../../model/types";
import { useDesk } from "../../queries/desk";
import { useShelfPreview, useShelve } from "../../queries/result";
import { ReasonSheet } from "../common/ReasonSheet";
import { StorePreview } from "./StorePreview";

const KEEP_REASONS = ["Оставили себе", "Ещё не решили с ценой", "Покажем позже"];

const DONE: Record<ShelfAction, string> = {
  SHOW: "Товар на сайте",
  HIDE: "Товар скрыт",
  LATER: "Покажем, когда товар придёт",
  KEEP_HIDDEN: "Оставили скрытым",
  UNDECIDED: "Решение снято",
};

interface Props {
  productId: string;
  /** Нет — карточка удалена или показ этой поставке не подчиняется. */
  card: SupplyShelfCard | undefined;
  onClose(): void;
}

export function ShelfSheet({ productId, card, onClose }: Props) {
  const { view } = useDesk();
  const client = useQueryClient();
  const products = useProductsByIds([productId]);
  const product = products.data?.find((p) => p.id === productId);
  const [editing, setEditing] = useState(false);
  const refresh = () => {
    void products.refetch();
    invalidateProductDerived(client);
    void client.invalidateQueries({ queryKey: supplyKeys.one(view.id) });
  };
  return (
    <>
      <Modal open onClose={onClose} title="Так увидит покупатель" size="dialog" backClose="supply-shelf" footer={card && <Decision card={card} onDone={onClose} />}>
        <QueryState isLoading={products.isLoading} isError={products.isError && !product} error={products.error} refetch={() => void products.refetch()} loadingLabel="Открываем карточку">
          {product ? (
            <div className="flex flex-col gap-4">
              {card && card.missing.length > 0 && <p className="rounded-[var(--r-md)] border border-[#77542A] bg-[#2A211A] px-3 py-2 text-[13px]">Чтобы показать товар, заполните: {card.missing.map((m) => LACK[m]).join(", ")}.</p>}
              <StorePreview product={product} />
              <Button variant={card && card.missing.length > 0 ? "accent" : "surface"} className="min-h-11" icon={<Pencil className="h-4 w-4" />} onClick={() => setEditing(true)}>
                {card && card.missing.length > 0 ? "Заполнить карточку" : "Изменить карточку"}
              </Button>
            </div>
          ) : (
            <p className="text-[14px]">Товар удалён из каталога.</p>
          )}
        </QueryState>
      </Modal>
      {product && <Editor open={editing} product={product} card={card} onSaved={refresh} onClose={() => setEditing(false)} />}
    </>
  );
}

function Editor({ open, product, card, onSaved, onClose }: { open: boolean; product: AdminProduct; card: SupplyShelfCard | undefined; onSaved(): void; onClose(): void }) {
  const lack = card?.missing[0];
  return <ProductModal open={open} product={product} initialStep={lack && LACK_STEP[lack]} onSaved={onSaved} onClose={onClose} />;
}

type Mode = "look" | "keep" | "hide";

function useDecision(card: SupplyShelfCard, onDone: () => void) {
  const [mode, setMode] = useState<Mode>("look");
  const [sent, setSent] = useState(false);
  const { busy, apply } = useShelve();
  const can = (a: ShelfAction) => card.refused[a] === undefined;
  const wanted: Record<Mode, ShelfAction | null> = { look: can("SHOW") ? "SHOW" : null, keep: "KEEP_HIDDEN", hide: "HIDE" };
  const action = wanted[mode];
  const preview = useShelfPreview(card.productId, action, sent);
  const token = preview.isFetching ? null : (preview.data?.token ?? null);
  const send = async (reason?: string) => {
    if (action === null || token === null) return;
    setSent(true);
    const queue = preview.data?.choices.includes("CLOSE") ? "CLOSE" : undefined;
    if (await apply({ productIds: [card.productId], action, queue, reason }, token)) {
      toast.success(DONE[action]);
      onDone();
    } else setSent(false);
  };
  return { mode, setMode, can, preview, ready: token !== null, busy, send };
}

type Deciding = ReturnType<typeof useDecision>;

/** Действия считает сервер: чего нельзя, того здесь нет. */
function Decision({ card, onDone }: { card: SupplyShelfCard; onDone(): void }) {
  const d = useDecision(card, onDone);
  if (d.preview.isError) {
    return (
      <div className="flex w-full flex-wrap items-center justify-between gap-2 text-[13px]">
        <span role="alert">{errorMessage(d.preview.error, undefined, "Не удалось проверить карточку")}</span>
        <Button onClick={() => void d.preview.refetch()}>Повторить</Button>
      </div>
    );
  }
  if (d.mode === "hide") return <Hiding decision={d} />;
  return (
    <div className="flex w-full flex-col gap-2">
      <Choices card={card} decision={d} />
      {d.mode === "keep" && (
        <ReasonSheet title="Не показывать на сайте" reasons={KEEP_REASONS} action="Оставить скрытым" variant="accent" busy={d.busy || !d.ready} onSay={(reason) => void d.send(reason)} onClose={() => d.setMode("look")}>
          Товар останется на складе, но покупатели его не увидят. Показать можно в любой момент.
        </ReasonSheet>
      )}
    </div>
  );
}

function Choices({ card, decision: d }: { card: SupplyShelfCard; decision: Deciding }) {
  const kept = card.plan?.state === "KEEP_HIDDEN";
  if (card.active) {
    return d.can("HIDE") ? (
      <Button variant="ghost" className="min-h-11" onClick={() => d.setMode("hide")}>
        Скрыть с сайта
      </Button>
    ) : null;
  }
  return (
    <>
      {d.can("SHOW") && (
        <Button variant="accent" size="lg" className="min-h-[52px] w-full" disabled={!d.ready} loading={d.busy && d.mode === "look"} onClick={() => void d.send()}>
          Всё верно, показать на сайте
        </Button>
      )}
      {kept ? (
        <p className="text-center text-[13px] text-[var(--text-muted)]">Решили не показывать{card.plan?.reason ? `: ${card.plan.reason}` : ""}</p>
      ) : (
        d.can("KEEP_HIDDEN") && (
          <Button variant="ghost" className="min-h-11" onClick={() => d.setMode("keep")}>
            Не показывать
          </Button>
        )
      )}
    </>
  );
}

function Hiding({ decision: d }: { decision: Deciding }) {
  const people = d.preview.data?.people ?? 0;
  return (
    <div className="flex w-full flex-col gap-2 text-[13px] leading-snug">
      <p>{people > 0 ? `Товар ждут покупатели: ${people}. Очередь закроется, и мы им сообщим.` : "Покупатели перестанут видеть товар. Остаток не изменится."}</p>
      <Button variant="danger" size="lg" className="min-h-[52px] w-full" disabled={!d.ready} loading={d.busy} onClick={() => void d.send()}>
        Скрыть с сайта
      </Button>
      <Button variant="ghost" className="min-h-11" disabled={d.busy} onClick={() => d.setMode("look")}>
        Не скрывать
      </Button>
    </div>
  );
}
