"use client";

/** Меню черновика: добавить, перечитать, начать заново, вернуть прошлую версию, удалить. */
import { History, ImagePlus, PencilLine, RotateCw, Trash2, Undo2 } from "lucide-react";
import { ActionMenu, type MenuItem } from "@/components/ui/ActionMenu";
import { Button } from "@shop/ui/admin-button";
import { useConfirm } from "@shop/ui/confirm";
import { toast } from "@shop/ui/toast";
import { suppliesApi } from "../../api";
import { restartText } from "../../model/restart";
import { useDesk } from "../../queries/desk";
import { rereadable, useReread } from "../documents/ReadingNotes";
import { orderItems } from "../order/OrderMenu";
import type { OrderSheet } from "../order/OrderSheets";

export function ReviewMenu({ onPictures, onLine, onOrder }: { onPictures: () => void; onLine: () => void; onOrder: (sheet: OrderSheet) => void }) {
  const { view, editable } = useDesk();
  const again = useAgainItems();
  const { remove, restore, busy } = useBin();
  if (view.deleted) {
    return view.mayEdit ? (
      <Button icon={<Undo2 className="h-4 w-4" />} loading={busy} onClick={() => void restore()}>
        Восстановить
      </Button>
    ) : null;
  }
  if (!editable) return null;
  const items: MenuItem[] = [
    { key: "pictures", label: "Добавить скрины", icon: <ImagePlus className="h-4 w-4" />, onSelect: onPictures },
    { key: "line", label: "Вписать товар", icon: <PencilLine className="h-4 w-4" />, onSelect: onLine },
    ...again,
    ...orderItems(view, onOrder),
    { key: "delete", label: "Удалить поставку", icon: <Trash2 className="h-4 w-4" />, danger: true, onSelect: () => void remove() },
  ];
  return <ActionMenu title={`Поставка №${view.id}`} items={items} trigger="header" label="Действия с поставкой" />;
}

function useBin() {
  const desk = useDesk();
  const confirm = useConfirm();
  const bin = (action: "DELETE" | "RESTORE") => desk.act("bin", { action }, (head) => suppliesApi.bin(desk.view.id, action, head), action === "RESTORE");
  return {
    busy: desk.lane.acting !== null,
    restore: () => bin("RESTORE"),
    remove: async () => {
      const ok = await confirm({ title: "Удалить поставку?", message: "Остатки не изменятся. Вернуть её можно в течение 30 дней.", confirmLabel: "Удалить", danger: true });
      if (ok && (await bin("DELETE"))) toast.info("Поставка удалена. Её можно восстановить");
    },
  };
}

/** Всё, что возвращает сверку назад: к скринам, к началу или к прошлой версии. */
function useAgainItems(): MenuItem[] {
  const desk = useDesk();
  const confirm = useConfirm();
  const reread = useReread();
  const { view } = desk;
  const readable = view.orders.filter(rereadable).map((o) => o.id);
  const text = restartText(view.restart);
  const restart = async () => {
    const ok = await confirm({ title: "Начать заново?", message: text.message, confirmLabel: "Начать заново", danger: true });
    if (ok && (await desk.act("restart", undefined, (head) => suppliesApi.restart(view.id, head), true))) toast.info("Начали заново. Прошлую версию можно вернуть в меню");
  };
  const former = async () => {
    const ok = await confirm({ title: "Вернуть прошлую версию?", message: "Вернутся ответы и правки, которые были до «Начать заново». Отвеченное после этого уйдёт, но останется в истории.", confirmLabel: "Вернуть" });
    if (ok && (await desk.act("former", undefined, (head) => suppliesApi.formerCheck(view.id, head), true))) toast.success("Прошлая версия вернулась");
  };
  return [
    { key: "reread", label: "Перечитать скрины", icon: <RotateCw className="h-4 w-4" />, disabled: readable.length === 0, hint: readable.length === 0 ? (text.pictured ? "Скрины ещё читаются" : "Сначала добавьте скрины заказа") : undefined, onSelect: () => void reread(readable) },
    { key: "restart", label: "Начать заново", icon: <Undo2 className="h-4 w-4" />, disabled: text.refused !== null, hint: text.refused ?? undefined, onSelect: () => void restart() },
    ...(view.restart?.former ? [{ key: "former", label: "Вернуть прошлую версию", hint: "До «Начать заново»", icon: <History className="h-4 w-4" />, onSelect: () => void former() }] : []),
  ];
}
