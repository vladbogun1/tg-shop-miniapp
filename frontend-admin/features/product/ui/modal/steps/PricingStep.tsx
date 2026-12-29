"use client";

import { PackageSearch } from "lucide-react";
import { Button } from "@shop/ui/admin-button";
import { StockLotsBlock, WaitLine } from "@/features/procurement";
import { Input } from "@/components/ui/Input";
import { Variants } from "../Variants";
import { ParcelSizeEditor } from "@/features/delivery";
import { useStockFix } from "../../stock/StockFixSheet";
import type { ProductCtx } from "../ctx";

/** Склад по партиям и варианты. Остаток исправляется сразу, несохранённые правки карточки при этом остаются. */
function StockSection({ x }: { x: ProductCtx }) {
  const { f, set, live, shelf, priceMinor, effectiveStock } = x;
  const { fixStock, stockFixUi } = useStockFix();
  return (
    <>
      {live && (
        <StockLotsBlock
          productId={live.id}
          priceMinor={priceMinor}
          total={effectiveStock}
          action={
            <Button size="sm" variant="surface" icon={<PackageSearch className="h-4 w-4" />} onClick={() => fixStock(live)}>
              Исправить остаток
            </Button>
          }
        />
      )}
      <Variants variants={f.variants} shelf={shelf} onChange={(v) => set("variants", v)} />
      {stockFixUi}
    </>
  );
}

export function PricingStep({ x }: { x: ProductCtx }) {
  const { f, set, product, priceMinor, priceMarginHint, compareAtInvalid } = x;
  return (
    <div className="flex flex-col gap-4">
      <Input
        label="Цена, ₴"
        inputMode="decimal"
        value={f.priceMajor}
        onChange={(e) => set("priceMajor", e.target.value)}
        placeholder="0"
        error={f.active && priceMinor <= 0 ? "Товару на витрине нужна цена" : undefined}
        hint={priceMarginHint ?? undefined}
      />
      <Input
        label="Старая цена, ₴"
        inputMode="decimal"
        value={f.compareAtMajor}
        onChange={(e) => set("compareAtMajor", e.target.value)}
        placeholder="не задана"
        error={compareAtInvalid ? "Должна быть больше текущей цены" : undefined}
        hint={compareAtInvalid ? undefined : "Зачёркнутая цена на сайте. Пусто или 0 — не показывать."}
      />
      <StockSection x={x} />
      {product?.id && <WaitLine productId={product.id} title={product.title} />}
      {/* Только у сохранённого товара: размеры сохраняются отдельно от формы, своим эндпоинтом. */}
      {product?.id && <ParcelSizeEditor productId={product.id} />}
    </div>
  );
}
