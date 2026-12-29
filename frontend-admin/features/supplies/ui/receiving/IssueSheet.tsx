"use client";

/** Разбор одной отложенной вещи: сколько их → что это → как поступить → что изменится. */
import { ArrowLeft, ChevronRight } from "lucide-react";
import { useState, type ReactNode } from "react";
import { Image } from "@/lib/image";
import { Button } from "@shop/ui/admin-button";
import { Modal } from "@shop/ui/overlay";
import { QtyStepper } from "@shop/ui/primitives";
import { toast } from "@shop/ui/toast";
import { units } from "../../model/format";
import { asksTerms, draftOf, goodsOfItem, replaceable, resolutionOf, shelves, waysOf, type IssueAction, type IssueDraft, type IssueGoods } from "../../model/issue";
import { asideKind, waitingOf } from "../../model/shipment";
import type { SupplyBoxHead, SupplyPosition, SupplyPutAside } from "../../model/types";
import { useDesk } from "../../queries/desk";
import { useResolve } from "../../queries/issues";
import { GoodsSearch } from "../review/GoodsSearch";
import { UnitButtons } from "./CountRow";
import { IssueCheck } from "./IssueCheck";
import { IssueTerms } from "./IssueTerms";

type Step = { at: "ways" } | { at: "goods" } | { at: "line" } | { at: "terms"; draft: IssueDraft } | { at: "check"; draft: IssueDraft };

const TITLE: Record<Step["at"], string> = { ways: "Как поступим?", goods: "Что это за товар?", line: "Вместо чего приехало?", terms: "Уточните", check: "Проверьте" };

export function IssueSheet({ box, item, onClose }: { box: SupplyBoxHead; item: SupplyPutAside; onClose(): void }) {
  const { view } = useDesk();
  const resolve = useResolve();
  const [goods, setGoods] = useState<IssueGoods | null>(() => goodsOfItem(item));
  const [step, setStep] = useState<Step>({ at: "ways" });

  const start = (action: IssueAction, line: SupplyPosition | null) => {
    const draft = draftOf(view, item, action, goods, line);
    setStep({ at: asksTerms(draft, item) ? "terms" : "check", draft });
  };
  const choose = (action: IssueAction | "PICK") => {
    if (action === "PICK") return setStep({ at: "goods" });
    if (action !== "REPLACEMENT" || !goods) return start(action, null);
    return setStep({ at: "line" });
  };
  const done = (text: string) => {
    toast.info(text);
    onClose();
  };
  const next = async (draft: IssueDraft) => {
    if (shelves(draft.action)) return setStep({ at: "check", draft });
    if (await resolve(resolutionOf(box.id, item, draft), null, null)) done("Решение записано");
  };

  const body = () => {
    if (!item.counted) return <Recount box={box} item={item} />;
    switch (step.at) {
      case "ways":
        return <Ways item={item} goods={goods} onChoose={choose} onAnother={() => setStep({ at: "goods" })} />;
      case "goods":
        return (
          <GoodsSearch
            start={item.title ?? ""}
            onPick={(card) => {
              setGoods(card);
              setStep({ at: "ways" });
            }}
          />
        );
      case "line":
        return goods && <Lines lines={replaceable(view, goods)} onPick={(line) => start("REPLACEMENT", line)} />;
      case "terms":
        return <IssueTerms item={item} draft={step.draft} onChange={(draft) => setStep({ at: "terms", draft })} onNext={() => void next(step.draft)} />;
      case "check":
        return <IssueCheck box={box.id} item={item} draft={step.draft} onTerms={() => setStep({ at: "terms", draft: step.draft })} onDone={done} />;
    }
  };
  return (
    <Modal open onClose={onClose} title={item.counted ? TITLE[step.at] : "Сколько их на самом деле?"} size="dialog" backClose="supply-issue">
      <div className="flex flex-col gap-4">
        {item.counted && step.at !== "ways" && (
          <button type="button" onClick={() => setStep({ at: "ways" })} className="focusable inline-flex min-h-9 items-center gap-1.5 self-start rounded-[var(--r-sm)] text-[13px] text-[var(--text-muted)] hover:text-[var(--text)] pointer-coarse:min-h-11">
            <ArrowLeft className="h-4 w-4" aria-hidden />
            Другое решение
          </button>
        )}
        {body()}
      </div>
    </Modal>
  );
}

function Thing({ goods, children }: { goods: Pick<IssueGoods, "title" | "variant" | "picture">; children: ReactNode }) {
  return (
    <div className="flex items-start gap-3 rounded-[var(--r-lg)] bg-[#FAFAFA] p-3 text-[#232326]">
      <Image imageKey={goods.picture} alt="" size={200} className="h-16 w-16 shrink-0 rounded-[var(--r-md)]" />
      <div className="min-w-0 text-[13px] leading-snug text-[#6D6D73]">
        <b className="block break-words text-[14px] text-[#232326]">{goods.title}</b>
        {goods.variant && <span className="block">{goods.variant}</span>}
        {children}
      </div>
    </div>
  );
}

function Option({ title, note, onClick }: { title: string; note: string; onClick(): void }) {
  return (
    <button type="button" onClick={onClick} className="focusable flex min-h-[60px] items-center justify-between gap-3 rounded-[var(--r-lg)] border border-[var(--line-strong)] bg-[var(--surface-2)] px-4 py-2.5 text-left hover:bg-[var(--surface-hover)]">
      <span className="min-w-0">
        <b className="block break-words text-[15px] font-semibold leading-snug">{title}</b>
        <span className="text-[13px] leading-snug text-[var(--text-muted)]">{note}</span>
      </span>
      <ChevronRight className="h-4 w-4 shrink-0 text-[var(--text-muted)]" aria-hidden />
    </button>
  );
}

function Ways({ item, goods, onChoose, onAnother }: { item: SupplyPutAside; goods: IssueGoods | null; onChoose(action: IssueAction | "PICK"): void; onAnother(): void }) {
  const { view } = useDesk();
  const found = goods !== null && goodsOfItem(item) === null;
  const written = { title: item.title ?? "Неизвестная вещь", variant: item.variant, picture: item.picture };
  return (
    <>
      <Thing goods={goods ?? written}>
        <span className="block">
          Отложено {units(item.left + item.leftDamaged)}
          {item.leftDamaged > 0 && `, из них брак ${item.leftDamaged}`}
        </span>
        <span className="block">{found ? `Записали как «${written.title}»` : asideKind(item)}</span>
      </Thing>
      {found && (
        <Button variant="ghost" className="min-h-11 self-start" onClick={onAnother}>
          Это другой товар
        </Button>
      )}
      <div className="flex flex-col gap-2">
        {waysOf(view, item, goods).map((w) => (
          <Option key={w.action} title={w.title} note={w.note} onClick={() => onChoose(w.action)} />
        ))}
      </div>
      {!view.finance && <p className="text-[13px] leading-snug text-[var(--text-muted)]">Отдельную покупку или подарок оформит админ с правом «Финансы».</p>}
    </>
  );
}

function Lines({ lines, onPick }: { lines: SupplyPosition[]; onPick(line: SupplyPosition): void }) {
  return (
    <div className="flex flex-col gap-2">
      <p className="text-[13px] leading-snug text-[var(--text-muted)]">Выберите заказанный товар, который не приехал. Его больше не будем ждать.</p>
      {lines.map((p) => (
        <Option key={p.id} title={[p.card?.title, p.card?.variant].filter(Boolean).join(" · ")} note={`${p.title ?? "Строка заказа"} · ждём ${units(waitingOf(p))}`} onClick={() => onPick(p)} />
      ))}
    </div>
  );
}

/** Два пересчёта разошлись: пока число не названо, решать нечего. */
function Recount({ box, item }: { box: SupplyBoxHead; item: SupplyPutAside }) {
  const desk = useDesk();
  const resolve = useResolve();
  const [n, setN] = useState<number | null>(null);
  const [damaged, setDamaged] = useState(0);
  const title = item.title ?? "Товар удалён из каталога";
  return (
    <>
      <Thing goods={{ title, variant: item.variant, picture: item.picture }}>
        <span className="block">
          Сначала насчитали {item.qty}, потом {item.again ?? "—"}
        </span>
      </Thing>
      <UnitButtons
        value={n}
        label={title}
        onChange={(next) => {
          setN(next);
          setDamaged((d) => Math.min(d, next));
        }}
      />
      {n !== null && n > 0 && (
        <div className="flex items-center justify-between gap-3 text-[14px]">
          <span>Из них брак</span>
          <QtyStepper min={0} max={n} value={damaged} onChange={setDamaged} decreaseLabel="Меньше брака" increaseLabel="Больше брака" />
        </div>
      )}
      <Button
        variant="accent"
        size="lg"
        className="min-h-[52px] w-full"
        disabled={n === null}
        loading={desk.lane.acting !== null || desk.settling}
        onClick={() => n !== null && void resolve({ box: Number(box.id), item: item.id, action: "COUNTED", qty: n, damaged }, null, null)}
      >
        {n === null ? "Укажите количество" : `Записать ${units(n)}`}
      </Button>
    </>
  );
}
