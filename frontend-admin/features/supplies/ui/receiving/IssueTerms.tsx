"use client";

import { Input } from "@/components/ui/Input";
import { Textarea } from "@/components/ui/Textarea";
import { Button } from "@shop/ui/admin-button";
import { QtyStepper } from "@shop/ui/primitives";
import { units } from "../../model/format";
import { limitsOf, missingIn, shelves, type IssueDraft } from "../../model/issue";
import type { SupplyPutAside } from "../../model/types";
import { useDesk } from "../../queries/desk";

const NOTE_MAX = 500;

const NOTE: Record<IssueDraft["action"], string> = {
  ORDERED: "Комментарий",
  REPLACEMENT: "Откуда известна доплата",
  PAID: "Откуда известна цена",
  SAMPLE: "Почему бесплатно",
  WAIT_RIGHT: "Что ответил поставщик, если ответил",
  RETURN: "Комментарий",
  ELSEWHERE: "Из какой поставки, если известно",
};
const HINT: Partial<Record<IssueDraft["action"], string>> = { PAID: "Например, сообщение продавца от 27 декабря", SAMPLE: "Например, продавец написал «подарок»" };

/** Сколько штук и то, без чего решение нельзя записать. */
export function IssueTerms({ item, draft, onChange, onNext }: { item: SupplyPutAside; draft: IssueDraft; onChange(next: IssueDraft): void; onNext(): void }) {
  const desk = useDesk();
  const most = limitsOf(desk.view, item, draft);
  const missing = missingIn(draft);
  const total = item.left + item.leftDamaged;
  const taken = draft.whole + draft.damaged;
  const surcharge = draft.action === "REPLACEMENT" && desk.view.finance;
  const noted = draft.action !== "REPLACEMENT" || (surcharge && draft.money.trim() !== "");
  return (
    <form
      className="flex flex-col gap-4"
      onSubmit={(e) => {
        e.preventDefault();
        if (missing === null) onNext();
      }}
    >
      {total > 1 && (
        <div className="panel flex flex-col gap-3 p-3 text-[14px]">
          {item.left > 0 && <Amount label={item.leftDamaged > 0 ? "Целых" : "Сколько штук"} value={draft.whole} max={Math.min(most.whole, most.all - draft.damaged)} onChange={(whole) => onChange({ ...draft, whole })} />}
          {most.damaged > 0 && <Amount label="Брак" value={draft.damaged} max={Math.min(most.damaged, most.all - draft.whole)} onChange={(damaged) => onChange({ ...draft, damaged })} />}
          {taken < total && <span className="text-[13px] text-[#F6B84B]">Ещё {units(total - taken)} останутся отложенными</span>}
        </div>
      )}
      {(draft.action === "PAID" || surcharge) && (
        <Input
          label={surcharge ? "Доплата за замену, ₴ (если была)" : "Закупка за штуку, ₴"}
          inputMode="decimal"
          className="text-[16px]"
          value={draft.money}
          onChange={(e) => onChange({ ...draft, money: e.target.value })}
        />
      )}
      {noted && <Textarea label={NOTE[draft.action]} rows={2} maxLength={NOTE_MAX} className="text-[16px]" placeholder={HINT[draft.action]} value={draft.note} onChange={(e) => onChange({ ...draft, note: e.target.value })} />}
      <Button type="submit" variant="accent" size="lg" className="min-h-[52px] w-full" disabled={missing !== null} loading={desk.lane.acting !== null}>
        {shelves(draft.action) ? "Дальше" : "Записать решение"}
      </Button>
      {missing !== null && (
        <span role="status" className="-mt-2 text-center text-[13px] text-[var(--text-muted)]">
          {missing}
        </span>
      )}
    </form>
  );
}

function Amount({ label, value, max, onChange }: { label: string; value: number; max: number; onChange(n: number): void }) {
  return (
    <div className="flex items-center justify-between gap-3">
      <span>{label}</span>
      <QtyStepper min={0} max={max} value={value} onChange={onChange} decreaseLabel={`Меньше: ${label}`} increaseLabel={`Больше: ${label}`} />
    </div>
  );
}
