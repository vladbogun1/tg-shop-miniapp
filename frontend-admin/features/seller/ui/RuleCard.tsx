"use client";

/** Кому достаётся новый заказ: всегда основному или по очереди так, чтобы обороты шли по долям и никто не вышел за лимит. */
import { useState } from "react";
import { Shuffle } from "lucide-react";
import { Button } from "@shop/ui/admin-button";
import { useConfirm } from "@shop/ui/confirm";
import { toMajor } from "@shop/core/money";
import { Input } from "@/components/ui/Input";
import { PanelHeader } from "@/components/ui/PanelHeader";
import { cn } from "@/lib/cn";
import { useSetRule } from "../queries";
import { amountMinor } from "../model/sellers";
import type { SellerRule, SellersOverview } from "../model/types";

function Choice({ checked, disabled, title, text, onPick }: { checked: boolean; disabled?: boolean; title: string; text: string; onPick: () => void }) {
  return (
    <label
      className={cn(
        "flex min-w-0 items-start gap-3 rounded-[var(--r-md)] border p-3.5 transition-colors",
        checked ? "border-[var(--accent)] bg-[var(--accent-soft)]" : "border-[var(--line)] bg-[var(--surface-2)]",
        disabled ? "cursor-not-allowed opacity-70" : "cursor-pointer hover:border-[var(--line-strong)]",
      )}
    >
      <input type="radio" name="seller-rule" checked={checked} disabled={disabled} onChange={onPick} className="mt-1 h-4 w-4 shrink-0 accent-[var(--accent)]" />
      <span className="min-w-0">
        <span className="block text-[14px] font-semibold text-[var(--ink)]">{title}</span>
        <span className="mt-0.5 block text-[13px] leading-snug text-[var(--text-muted)]">{text}</span>
      </span>
    </label>
  );
}

const SWITCH_ON = (
  <div className="flex flex-col gap-2">
    <p>Счёт, чек и ТТН каждого нового заказа пойдут от того ФОПа, которому он достался. Уже оформленные заказы не сдвинутся.</p>
    <p>Прежде чем включать, согласуйте такое деление с бухгалтером.</p>
  </div>
);

export function RuleCard({ data }: { data: SellersOverview }) {
  const [rule, setRule] = useState<SellerRule>(data.rule);
  const [reserve, setReserve] = useState(data.reserveMinor ? String(toMajor(data.reserveMinor)) : "");
  const ask = useConfirm();
  const save = useSetRule();
  const main = data.sellers.find((s) => s.main);
  const reserveMinor = amountMinor(reserve);
  // Поле запаса видно только при делении: иначе ошибка в нём запирала бы кнопку без объяснения.
  const invalid = rule === "TURNOVER" && reserveMinor === undefined;
  const dirty = rule !== data.rule || (rule === "TURNOVER" && (reserveMinor ?? 0) !== data.reserveMinor);
  const blocked = data.rule === "FIXED" ? data.turnoverBlocked : null;
  const submit = async () => {
    if (invalid) return;
    const turningOn = rule === "TURNOVER" && data.rule !== "TURNOVER";
    if (turningOn && !(await ask({ title: "Делить новые заказы между ФОПами?", message: SWITCH_ON, confirmLabel: "Включить" }))) return;
    save.mutate({ rule, reserveMinor: rule === "TURNOVER" ? (reserveMinor ?? 0) : data.reserveMinor });
  };
  return (
    <section className="panel min-w-0 p-3 sm:p-5" aria-label="Кому новый заказ">
      <PanelHeader icon={Shuffle} title="Кому новый заказ" description="ФОП закрепляется за заказом при оформлении. В карточке заказа его можно сменить." />
      <div className="flex min-w-0 flex-col gap-3">
        <Choice checked={rule === "FIXED"} title={`Всегда основному${main ? `: ${main.name}` : ""}`} text="Основной выбирается в «Доставке»: чей кабинет создаёт ТТН, тот и продаёт." onPick={() => setRule("FIXED")} />
        <Choice
          checked={rule === "TURNOVER"}
          disabled={!!blocked}
          title="По обороту"
          text={blocked ? `Пока нельзя: ${blocked}` : "Заказ получает тот, кто отстаёт от своей доли. Кому заказ не помещается в лимит, того пропускаем."}
          onPick={() => setRule("TURNOVER")}
        />
        {rule === "TURNOVER" && (
          <div className="max-w-sm">
            <Input
              label="Не доходить до лимита на, ₴"
              inputMode="decimal"
              autoComplete="off"
              value={reserve}
              onChange={(e) => setReserve(e.target.value)}
              error={reserveMinor === undefined ? "Введите сумму, например 50000" : undefined}
              hint="Запас на доплаты и заказы, оформленные одновременно"
            />
          </div>
        )}
        <Button variant="accent" className="self-start max-sm:w-full" loading={save.isPending} disabled={!dirty || invalid} onClick={() => void submit()}>
          Сохранить правило
        </Button>
      </div>
    </section>
  );
}
