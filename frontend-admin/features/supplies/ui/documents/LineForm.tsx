"use client";

import { useState } from "react";
import { Input } from "@/components/ui/Input";
import { Button } from "@shop/ui/admin-button";
import type { NewLine } from "../../model/types";
import { cleanValue, VALUE_HINT } from "../../model/value";

interface Props {
  /** Документ, в который добавляют; у новой поставки его ещё нет. */
  documentId: string | null;
  /** Без «Финансов» цену закупки не вводят. */
  finance: boolean;
  submit: string;
  busy: boolean;
  onSubmit(line: NewLine): void;
}

/** Строка заказа руками. Товар магазина подберут по названию, как и для прочитанной. */
export function LineForm({ documentId, finance, submit, busy, onSubmit }: Props) {
  const [title, setTitle] = useState("");
  const [variant, setVariant] = useState("");
  const [qty, setQty] = useState("1");
  const [price, setPrice] = useState("");
  const [tried, setTried] = useState(false);
  const count = cleanValue("count", qty);
  const unitPrice = cleanValue("money", price);
  const ready = title.trim() !== "" && Boolean(count) && unitPrice !== null;
  return (
    <form
      className="flex flex-col gap-3"
      onSubmit={(e) => {
        e.preventDefault();
        setTried(true);
        if (!ready || !count) return;
        onSubmit({
          title: title.trim(),
          qty: count,
          ...(documentId ? { documentId } : {}),
          ...(variant.trim() ? { variant: variant.trim() } : {}),
          ...(finance && unitPrice ? { unitPrice } : {}),
        } as NewLine);
      }}
    >
      <Input label="Товар" value={title} onChange={(e) => setTitle(e.target.value)} placeholder="Например: AJAZZ AK820 Pro" maxLength={255} className="text-[16px]" error={tried && title.trim() === "" ? "Напишите, что за товар" : undefined} />
      <Input label="Цвет и исполнение" value={variant} onChange={(e) => setVariant(e.target.value)} placeholder="Например: белый" maxLength={255} className="text-[16px]" />
      <div className="grid grid-cols-2 gap-3">
        <Input label="Сколько штук" value={qty} onChange={(e) => setQty(e.target.value)} inputMode="numeric" className="text-[16px]" error={tried && !count ? VALUE_HINT.count : undefined} />
        {finance && <Input label="Цена за штуку" value={price} onChange={(e) => setPrice(e.target.value)} inputMode="decimal" placeholder="В валюте заказа" className="text-[16px]" error={tried && unitPrice === null ? VALUE_HINT.money : undefined} />}
      </div>
      <Button type="submit" variant="accent" size="lg" loading={busy} className="mt-1 min-h-[52px]">
        {submit}
      </Button>
    </form>
  );
}
