"use client";

/** Общее для частей карточки: попросить ИИ переделать и остановить его. */
import { RotateCw, Undo2 } from "lucide-react";
import { Button } from "@shop/ui/admin-button";
import { suppliesApi } from "../../api";
import { PART_OF } from "../../model/card";
import type { CardsCommand, SupplyField, SupplyNewCard } from "../../model/types";
import { useDesk } from "../../queries/desk";

type Part = NonNullable<CardsCommand["parts"]>[number];

export function useCards(card: SupplyNewCard) {
  const desk = useDesk();
  return {
    busy: desk.lane.acting !== null || desk.settling,
    generate: (parts?: Part[]) => {
      const body: CardsCommand = { cards: [card.key], ...(parts ? { parts } : {}) };
      return desk.act("cards", body, (head) => suppliesApi.generateCards(desk.view.id, body, head), true);
    },
    stop: () => {
      const body: CardsCommand = { cards: [card.key] };
      return desk.act("cards-stop", body, (head) => suppliesApi.stopCards(desk.view.id, body, head), true);
    },
  };
}

/** Переделать одну часть; прежний ответ ИИ остаётся, к нему можно вернуться. */
export function Regenerate({ card, field, label, onBack }: { card: SupplyNewCard; field: SupplyField; label: string; onBack(v: string): void }) {
  const { editable } = useDesk();
  const cards = useCards(card);
  const part = PART_OF[field];
  const before = card.previous[field];
  if (!editable || !part || card.state !== "DONE") return null;
  return (
    <div className="flex flex-wrap gap-2">
      <Button size="sm" variant="ghost" icon={<RotateCw className="h-4 w-4" />} disabled={cards.busy} onClick={() => void cards.generate([part])}>
        {label}
      </Button>
      {before && before !== card.values[field] && (
        <Button size="sm" variant="ghost" icon={<Undo2 className="h-4 w-4" />} onClick={() => onBack(before)}>
          Вернуть прежнее
        </Button>
      )}
    </div>
  );
}
