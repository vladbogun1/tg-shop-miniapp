"use client";

/**
 * Карточка нового товара. Заполняет её ИИ, поправить можно любое поле; покупатель увидит товар только после отдельного
 * решения о показе. Правки сохраняются сами, как и вся сверка.
 */
import { Plus, RotateCw, Search, Sparkles, Square, Undo2, X } from "lucide-react";
import { useMemo, useState } from "react";
import { Input } from "@/components/ui/Input";
import { Textarea } from "@/components/ui/Textarea";
import { BrandCombobox, CategoryTreeSelect, SpecsForm, useBrandsQuery, useCategoriesQuery, useSpecAttributesQuery, useSpecGroupsQuery } from "@/features/catalog";
import { Image } from "@/lib/image";
import { money } from "@shop/core/money";
import { Button } from "@shop/ui/admin-button";
import { useConfirm } from "@shop/ui/confirm";
import { Modal } from "@shop/ui/overlay";
import { useStateFrom } from "@shop/ui/use-state-from";
import { suppliesApi } from "../../api";
import { addPhoto, FIELD_LABEL_CARD, PART_OF, photosOf, specsOf } from "../../model/card";
import { whyReading } from "../../model/format";
import type { CardsCommand, SupplyField, SupplyNewCard } from "../../model/types";
import { useDesk } from "../../queries/desk";
import { EditableValue } from "../ledger/EditableValue";
import { CandidateList } from "./CandidateList";

type Part = NonNullable<CardsCommand["parts"]>[number];

export function CardSheet({ card, onClose }: { card: SupplyNewCard; onClose: () => void }) {
  const [ours, setOurs] = useState(false);
  return (
    <Modal open onClose={onClose} title={ours ? "Такой товар уже есть" : "Новая карточка"} size="lg" backClose="supply-card" footer={<Button size="lg" className="w-full" onClick={ours ? () => setOurs(false) : onClose}>{ours ? "Назад к карточке" : "Готово"}</Button>}>
      {ours ? <Ours card={card} onDone={onClose} /> : <Fields card={card} onOurs={() => setOurs(true)} />}
    </Modal>
  );
}

/** Строки карточки уходят на существующий товар; карточка без строк исчезает сама. */
function Ours({ card, onDone }: { card: SupplyNewCard; onDone: () => void }) {
  const desk = useDesk();
  const pairs = desk.pairs.filter((p) => card.lines.some((l) => l.key === p.position.key));
  const [at, setAt] = useState(0);
  const pair = pairs[at];
  if (!pair) return null;
  const p = pair.position;
  return (
    <div className="flex flex-col gap-3">
      <p className="text-[14px]">
        {pairs.length > 1 && `${at + 1} из ${pairs.length} · `}
        <b>{p.titleRu ?? p.title}</b> {p.variantRu ?? p.variant}
      </p>
      <CandidateList
        key={p.id}
        supplyId={desk.view.id}
        lineId={p.id}
        chosen={null}
        busy={false}
        onPick={(value) => {
          desk.edit("PRODUCT", p.id, value, p.fields.PRODUCT);
          if (at + 1 < pairs.length) setAt(at + 1);
          else onDone();
        }}
      />
    </div>
  );
}

function Fields({ card, onOurs }: { card: SupplyNewCard; onOurs: () => void }) {
  const desk = useDesk();
  const locked = !desk.editable;
  const value = (f: SupplyField) => desk.value(f, card.key, card.values[f]);
  const edit = (f: SupplyField, v: string) => desk.edit(f, card.key, v, card.values[f]);
  return (
    <div className="flex flex-col gap-4">
      <Filling card={card} />
      <Warnings card={card} />
      <Photos value={value("CARD_PHOTOS")} locked={locked} onChange={(v) => edit("CARD_PHOTOS", v)} card={card} />
      <div>
        <span className="field-label">Название</span>
        <div className="text-[16px] font-semibold">
          <EditableValue field="CARD_TITLE" target={card.key} server={card.values.CARD_TITLE} kind="text" label="Название" empty="Впишите название" />
        </div>
      </div>
      <div>
        <span className="field-label">Цена продажи</span>
        <div className="font-display text-[20px] font-bold">
          <EditableValue field="CARD_PRICE" target={card.key} server={card.values.CARD_PRICE} kind="money" sign="₴" label="Цена продажи" empty="Не указана" />
        </div>
        {card.suggestedMinor !== null && <span className="text-[12px] text-[var(--text-muted)]">По расчёту {money(card.suggestedMinor)}: закупка × курс × 2. Подтвердите её при приёмке</span>}
      </div>
      <fieldset disabled={locked} className="flex flex-col gap-4">
        <Place value={value} edit={edit} />
        <Text key={value("CARD_TEXT")} value={value("CARD_TEXT")} onSave={(v) => edit("CARD_TEXT", v)} />
        <Regenerate card={card} field="CARD_TEXT" label="Написать заново" onBack={(v) => edit("CARD_TEXT", v)} />
        <Specs category={value("CARD_CATEGORY")} json={value("CARD_SPECS")} onSave={(v) => edit("CARD_SPECS", v)} />
      </fieldset>
      {!locked && <Whole card={card} onOurs={onOurs} />}
      <p className="text-[12px] text-[var(--text-muted)]">Украинский и английский переведём, когда карточка появится в магазине.</p>
    </div>
  );
}

function useCards(card: SupplyNewCard) {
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

/** Что сейчас делает ИИ. Пока он работает, поля уже можно заполнять: написанное человеком он не тронет. */
function Filling({ card }: { card: SupplyNewCard }) {
  const { editable } = useDesk();
  const cards = useCards(card);
  if (card.state === "DONE") return null;
  if (card.state === "WORKING") {
    return (
      <div className="flex flex-wrap items-center gap-3 rounded-[var(--r-lg)] bg-[var(--surface-2)] p-3.5">
        <Sparkles className="h-5 w-5 animate-pulse text-[var(--accent)] motion-reduce:animate-none" aria-hidden />
        <div className="min-w-0 flex-1 basis-44" role="status">
          <b className="block text-[14px]">ИИ заполняет карточку</b>
          <span className="text-[13px] text-[var(--text-muted)]">Окно можно закрыть и продолжить сверку</span>
        </div>
        {editable && (
          <Button size="sm" variant="ghost" icon={<Square className="h-3.5 w-3.5" />} disabled={cards.busy} onClick={() => void cards.stop()}>
            Остановить
          </Button>
        )}
      </div>
    );
  }
  const failed = card.state === "FAILED";
  return (
    <div className="flex flex-wrap items-center gap-3 rounded-[var(--r-lg)] bg-[var(--surface-2)] p-3.5">
      <div className="min-w-0 flex-1 basis-44">
        <b className="block text-[14px]">{failed ? "ИИ не заполнил карточку" : "Карточка ещё не заполнена"}</b>
        <span className="text-[13px] text-[var(--text-muted)]">{failed && card.error ? whyReading(card.error) : "Название, описание, характеристики и фото найдёт ИИ. Можно заполнить и самому"}</span>
      </div>
      {editable && (
        <Button size="sm" icon={<Sparkles className="h-4 w-4" />} loading={cards.busy} onClick={() => void cards.generate()}>
          {failed ? "Повторить" : "Заполнить"}
        </Button>
      )}
    </div>
  );
}

function Warnings({ card }: { card: SupplyNewCard }) {
  const lines = [
    card.otherGoods && "Вы поменяли раздел или бренд, поэтому ответ ИИ не подходит. Заполните карточку заново",
    card.sameTitle && "Товар с таким названием уже есть. Уточните название или выберите его из магазина",
    card.missing.length > 0 && `Не хватает: ${card.missing.map((f) => FIELD_LABEL_CARD[f] ?? f).join(", ")}`,
    card.notes,
  ].filter(Boolean);
  if (lines.length === 0) return null;
  return (
    <ul className="flex flex-col gap-1 text-[13px] leading-snug text-[#F6B84B]">
      {lines.map((l) => (
        <li key={String(l)}>{l}</li>
      ))}
    </ul>
  );
}

function Place({ value, edit }: { value(f: SupplyField): string; edit(f: SupplyField, v: string): void }) {
  const categories = useCategoriesQuery();
  const brands = useBrandsQuery();
  const name = value("CARD_BRAND");
  const brand = brands.data?.find((b) => b.name.toLowerCase() === name.toLowerCase());
  return (
    <div className="grid gap-4 sm:grid-cols-2">
      <CategoryTreeSelect categories={categories.data ?? []} value={value("CARD_CATEGORY")} onChange={(id) => edit("CARD_CATEGORY", id)} label="Категория" />
      <BrandCombobox brands={brands.data ?? []} value={{ id: brand?.id ?? null, name }} onChange={(b) => edit("CARD_BRAND", b.name)} />
    </div>
  );
}

function Text({ value, onSave }: { value: string; onSave(v: string): void }) {
  const [text, setText] = useState(value);
  return <Textarea label="Описание" rows={6} maxLength={5000} value={text} onChange={(e) => setText(e.target.value)} onBlur={() => text.trim() !== value && onSave(text.trim())} className="text-[16px]" />;
}

function Specs({ category, json, onSave }: { category: string; json: string; onSave(v: string): void }) {
  const attrs = useSpecAttributesQuery(category || undefined, category !== "");
  const groups = useSpecGroupsQuery();
  const saved = useMemo(() => specsOf(json), [json]);
  const [specs, setSpecs] = useStateFrom(json, () => saved);
  if (category === "") return <p className="text-[13px] text-[var(--text-muted)]">Характеристики появятся, когда выберете категорию.</p>;
  if (!attrs.data || !groups.data) return null;
  return (
    <div
      // Характеристик много: сохраняем, когда человек вышел из поля, а не на каждую букву.
      onBlur={() => {
        const next = JSON.stringify(specs);
        if (next !== JSON.stringify(saved)) onSave(next);
      }}
    >
      <span className="field-label">Характеристики</span>
      <SpecsForm attrs={attrs.data} groups={groups.data} specs={specs} onChange={setSpecs} resetKey={`${category}:${json}`} highlightMissing />
    </div>
  );
}

function Photos({ value, locked, onChange, card }: { value: string; locked: boolean; onChange(v: string): void; card: SupplyNewCard }) {
  const [link, setLink] = useState("");
  const [bad, setBad] = useState<string | null>(null);
  const list = photosOf(value);
  const add = () => {
    const next = addPhoto(list, link);
    if (typeof next === "string") return setBad(next);
    onChange(next.join("\n"));
    setLink("");
    setBad(null);
  };
  return (
    <div className="flex flex-col gap-2">
      <span className="field-label">Фото · первое станет обложкой</span>
      <ul className="grid grid-cols-3 gap-2 sm:grid-cols-5">
        {list.map((src, i) => (
          <li key={src} className="relative">
            <button type="button" disabled={locked || i === 0} aria-label={i === 0 ? "Обложка" : `Сделать фото ${i + 1} обложкой`} onClick={() => onChange([src, ...list.filter((x) => x !== src)].join("\n"))} className="focusable block w-full rounded-[var(--r-md)]">
              <Image src={src} alt="" size={300} className="aspect-square w-full rounded-[var(--r-md)] bg-white" />
            </button>
            {!locked && (
              <button type="button" aria-label={`Убрать фото ${i + 1}`} onClick={() => onChange(list.filter((x) => x !== src).join("\n"))} className="focusable absolute right-0 top-0 grid h-11 w-11 place-items-start justify-items-end p-1.5">
                <span className="grid h-7 w-7 place-items-center rounded-full bg-black/70 text-white">
                  <X className="h-4 w-4" aria-hidden />
                </span>
              </button>
            )}
          </li>
        ))}
      </ul>
      {list.length === 0 && <p className="text-[13px] text-[var(--text-muted)]">Фото пока нет.</p>}
      {!locked && (
        <div className="flex items-end gap-2">
          <div className="min-w-0 flex-1">
            <Input value={link} onChange={(e) => setLink(e.target.value)} type="url" inputMode="url" placeholder="Ссылка на фото" aria-label="Ссылка на фото" error={bad ?? undefined} className="text-[16px]" />
          </div>
          <Button icon={<Plus className="h-4 w-4" />} disabled={link.trim() === ""} onClick={add}>
            Добавить
          </Button>
        </div>
      )}
      <Regenerate card={card} field="CARD_PHOTOS" label="Найти другие фото" onBack={onChange} />
    </div>
  );
}

/** Переделать одну часть; прежний ответ ИИ остаётся, к нему можно вернуться. */
function Regenerate({ card, field, label, onBack }: { card: SupplyNewCard; field: SupplyField; label: string; onBack(v: string): void }) {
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

function Whole({ card, onOurs }: { card: SupplyNewCard; onOurs: () => void }) {
  const cards = useCards(card);
  const confirm = useConfirm();
  const again = async () => {
    if (await confirm({ title: "Заполнить карточку заново?", message: "Цена и всё, что вы исправили сами, останутся.", confirmLabel: "Заполнить заново" })) await cards.generate();
  };
  return (
    <div className="flex flex-col gap-2 border-t border-[var(--line)] pt-4 sm:flex-row">
      {card.state === "DONE" && (
        <Button icon={<RotateCw className="h-4 w-4" />} disabled={cards.busy} onClick={() => void again()}>
          Заполнить заново
        </Button>
      )}
      <Button variant="ghost" icon={<Search className="h-4 w-4" />} onClick={onOurs}>
        Такой товар у нас уже есть
      </Button>
    </div>
  );
}
