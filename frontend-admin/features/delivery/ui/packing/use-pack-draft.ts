"use client";

/**
 * Выбор коробки и вес до «Упаковано» — на вкладку браузера (sessionStorage), по заказу. Отказ Новой почты,
 * перечитанный список или обновлённая страница не сбрасывают свои размеры и вес; после «Упаковано» черновик стирается.
 */
import { useCallback } from "react";
import { useStateFrom } from "@shop/ui/use-state-from";
import { createStorage } from "@shop/core/storage";
import type { PackChoice, PackPlace } from "../../model/packing";

const store = createStorage("session", "admin-pack-");

interface Draft {
  picked: PackChoice | null;
  weight: string;
  /** Места после первого — пусто, если посылка одним местом. */
  more: PackPlace[];
}

const EMPTY: Draft = { picked: null, weight: "", more: [] };

function isChoice(x: unknown): x is PackChoice {
  const k = (x as { kind?: unknown } | null)?.kind;
  return k === "box" || k === "custom";
}

function places(x: unknown): PackPlace[] {
  if (!Array.isArray(x)) return [];
  return x.map((p: { choice?: unknown; weight?: unknown }) => ({
    choice: isChoice(p?.choice) ? p.choice : null,
    weight: typeof p?.weight === "string" ? p.weight : "",
  }));
}

function readDraft(orderId: string): Draft {
  const saved = store.getJson<Draft>(orderId);
  const picked = saved?.picked;
  return {
    picked: isChoice(picked) ? picked : null,
    weight: typeof saved?.weight === "string" ? saved.weight : "",
    more: places(saved?.more),
  };
}

export function usePackDraft(orderId: string) {
  // Экран монтируется после гидрации (AuthGate): черновик читаем сразу и заново — при смене заказа.
  const [draft, setDraft] = useStateFrom(orderId, () => readDraft(orderId));

  const update = useCallback(
    (patch: Partial<Draft>) =>
      setDraft((prev) => {
        const next = { ...prev, ...patch };
        store.setJson(orderId, next);
        return next;
      }),
    [orderId, setDraft],
  );
  const clear = useCallback(() => {
    store.removeItem(orderId);
    setDraft(EMPTY);
  }, [orderId, setDraft]);

  return {
    picked: draft.picked,
    weight: draft.weight,
    more: draft.more,
    setPicked: (picked: PackChoice | null) => update({ picked }),
    setWeight: (weight: string) => update({ weight }),
    setMore: (more: PackPlace[]) => update({ more }),
    clear,
  };
}
