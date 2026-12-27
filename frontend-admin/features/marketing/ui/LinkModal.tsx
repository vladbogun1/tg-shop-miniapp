"use client";

import { newIdempotencyKey } from "@shop/core/http";
import { formatMoment, now } from "@shop/core/time";
import { Button } from "@shop/ui/admin-button";
import { Modal, ModalCancel } from "@shop/ui/overlay";
import { useState } from "react";
import { copyText } from "@/components/ui/CopyButton";
import { Input } from "@/components/ui/Input";
import { SegmentedControl } from "@/components/ui/SegmentedControl";
import { Select } from "@/components/ui/Select";
import { CategoryTreeSelect, useCategoriesQuery } from "@/features/catalog";
import { ProductPickModal } from "@/features/product";
import { productStock } from "@/lib/stock";
import { autoName, formProblem, toInput, withPlacement, type LinkForm } from "../model/link-form";
import { LOCALE_OPTIONS, opensMiniApp, PLACEMENT_OPTIONS, targetOptions } from "../model/placement";
import type { AdLink } from "../model/types";
import { useCreateAdLink } from "../queries";
import { Warning } from "./bits";
import { LinkBox } from "./LinkBox";

const day = () => formatMoment(now().toISOString(), { day: "2-digit", month: "2-digit" });

function ProductField({ form, onChange }: { form: LinkForm; onChange: (p: Partial<LinkForm>) => void }) {
  const [picking, setPicking] = useState(false);
  const [sold, setSold] = useState(false);
  return (
    <div className="flex min-w-0 flex-col gap-2">
      <div className="flex min-w-0 items-center gap-2">
        <span className="min-w-0 flex-1 text-[14px] font-semibold text-[var(--text)]">{form.productTitle || "Товар не выбран"}</span>
        <Button onClick={() => setPicking(true)}>{form.productId ? "Другой" : "Выбрать товар"}</Button>
      </div>
      {sold && <Warning text="Этого товара сейчас нет в наличии. Рекламировать его невыгодно." />}
      <ProductPickModal
        open={picking}
        title="Какой товар рекламируем?"
        selectedId={form.productId}
        onClose={() => setPicking(false)}
        onPick={(p) => {
          setSold(productStock(p) <= 0);
          onChange({ productId: p.id, productTitle: p.title });
        }}
      />
    </div>
  );
}

function TargetField({ form, onChange }: { form: LinkForm; onChange: (p: Partial<LinkForm>) => void }) {
  const categories = useCategoriesQuery({ enabled: form.target === "CATEGORY" }).data ?? [];
  switch (form.target) {
    case "PRODUCT":
      return <ProductField form={form} onChange={onChange} />;
    case "CATEGORY":
      return (
        <CategoryTreeSelect
          mode="any"
          categories={categories}
          value={form.categoryId}
          onChange={(id) => onChange({ categoryId: id, categoryTitle: categories.find((c) => c.id === id)?.name ?? "" })}
          placeholder="Выберите раздел"
        />
      );
    case "SEARCH":
      return <Input aria-label="Что искать" value={form.query} maxLength={120} onChange={(e) => onChange({ query: e.target.value })} placeholder="Например: attack shark" />;
    case "HOME":
      return <Warning text="С главной покупают реже: человек видел в ролике конкретную вещь. Лучше вести сразу на неё." />;
  }
}

/** Новая ссылка: где размещаем → что открываем → «Создать и скопировать» → готовый адрес и куда его вставить. */
export function LinkModal({ initial, onClose }: { initial: LinkForm; onClose: () => void }) {
  const [form, setForm] = useState(initial);
  const [requestId] = useState(newIdempotencyKey);
  const [ready, setReady] = useState<{ link: AdLink; copied: boolean } | null>(null);
  const [tried, setTried] = useState(false);
  const create = useCreateAdLink((link) => {
    void (link.url ? copyText(link.url) : Promise.resolve(false)).then((copied) => setReady({ link, copied }));
  });
  const patch = (p: Partial<LinkForm>) => setForm((f) => ({ ...f, ...p }));
  const problem = formProblem(form);

  if (ready) {
    return (
      <Modal open onClose={onClose} title="Ссылка готова" size="dialog" footer={<Button onClick={onClose}>Готово</Button>}>
        <p className="mb-3 text-[14px] font-semibold text-[var(--text)]">{ready.link.name}</p>
        <LinkBox link={ready.link} copied={ready.copied} />
      </Modal>
    );
  }

  return (
    <Modal
      open
      onClose={onClose}
      title="Новая ссылка"
      size="dialog"
      closeOnBackdrop={false}
      footer={
        <>
          <ModalCancel />
          <Button
            variant="accent"
            loading={create.isPending}
            onClick={() => {
              setTried(true);
              if (!problem) create.mutate(toInput(form, day(), requestId));
            }}
          >
            Создать и скопировать
          </Button>
        </>
      }
    >
      <div className="flex min-w-0 flex-col gap-5">
        <Select label="Где размещаем" value={form.placement} options={PLACEMENT_OPTIONS} onChange={(p) => setForm((f) => withPlacement(f, p))} />
        <div className="flex min-w-0 flex-col gap-2">
          <span className="field-label">Что открывается</span>
          <SegmentedControl size="sm" className="self-start" options={targetOptions(form.placement)} value={form.target} onChange={(target) => patch({ target })} />
          <TargetField form={form} onChange={patch} />
          {tried && problem && <p role="alert" className="text-[12.5px] text-[var(--danger-ink)]">{problem}</p>}
        </div>
        {!opensMiniApp(form.placement) && (
          <div className="flex min-w-0 flex-col gap-2">
            <span className="field-label">Язык страницы</span>
            <SegmentedControl size="sm" className="self-start" options={LOCALE_OPTIONS} value={form.locale} onChange={(locale) => patch({ locale })} />
          </div>
        )}
        <Input
          label="Название для себя"
          value={form.name}
          maxLength={120}
          onChange={(e) => patch({ name: e.target.value })}
          placeholder={autoName(form, day()) || "Соберётся само"}
          hint="Покупатель его не видит. На каждый ролик делайте свою ссылку: будет видно, какой продаёт."
        />
      </div>
    </Modal>
  );
}
