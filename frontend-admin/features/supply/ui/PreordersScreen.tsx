"use client";

/**
 * «Поставки» (route "/preorders", вариант B макета): слева колонка входов — статусы поставок, «Что заказать» (чего ждут
 * покупатели), «Поставщики» — со счётчиками; на телефоне это лента чипов. `?tab=demand` открывает «Что заказать»,
 * `?tab=drafts` — черновики «Поставки с ИИ».
 * `?newProduct=<id>` открывает форму новой поставки с этим товаром (из карточки товара и «Ждут»).
 */
import { Button } from "@shop/ui/admin-button";
import { Plus, Sparkles } from "lucide-react";
import { useRouter, useSearchParams } from "next/navigation";
import { Suspense, useState } from "react";
import { useOnChange } from "@shop/ui/use-on-change";
import { PageHeader } from "@/components/layout/PageHeader";
import {
  BatchFormModal,
  SupplierModal,
  isOpenStatus,
  useDemand,
  type BatchFilter,
  type BatchPreset,
  type Demand,
  type SeedLine,
} from "@/features/procurement";
import { PICK_PRODUCTS_STALE_MS, ProductPickModal, useProductsQuery } from "@/features/product";
import { useNewProductLink } from "./use-new-product-link";
import { useBatchesList, useSuppliersList } from "../queries";
import { useDrafts } from "../queries-drafts";
import { BatchList } from "./BatchList";
import { BatchRail, type RailItem, type SupplyView } from "./BatchRail";
import { DemandList } from "./DemandList";
import { SupplyAiModal } from "./ai/SupplyAiModal";
import { DraftList } from "./drafts/DraftList";
import { StartDraftModal } from "./drafts/StartDraftModal";
import { SuppliersList } from "./SuppliersList";

function seedOf(d: Demand): SeedLine {
  return {
    productId: d.productId,
    variantId: d.variantId,
    title: d.title,
    variantName: d.variantName,
    imageUrl: d.imageUrl,
    qty: Math.max(1, d.units),
  };
}

export function PreordersScreen() {
  return (
    <Suspense fallback={null}>
      <PreordersBody />
    </Suspense>
  );
}

function PreordersBody() {
  const router = useRouter();
  const params = useSearchParams();
  const tab = params.get("tab");
  const [view, setView] = useState<SupplyView>(tab === "demand" || tab === "drafts" ? tab : "open");
  useOnChange(tab, (t) => {
    if (t === "demand" || t === "drafts") setView(t);
  });
  const [form, setForm] = useState<{
    seed: SeedLine[];
    preset?: BatchPreset;
  } | null>(null);
  const [aiOpen, setAiOpen] = useState(false);
  const [startOpen, setStartOpen] = useState(false);
  const [supplierModal, setSupplierModal] = useState(false);

  const demandQ = useDemand();
  const allQ = useBatchesList("all");
  const draftsQ = useDrafts();
  const suppliersQ = useSuppliersList();
  // Весь каталог (≈1,8 МБ) — только для ссылки «?newProduct=»; окно выбора товара грузит его само, когда открыто.
  const newProduct = params.get("newProduct");
  const productsQ = useProductsQuery({ staleTime: PICK_PRODUCTS_STALE_MS, enabled: !!newProduct });

  const batches = allQ.data ?? [];
  const drafts = draftsQ.data ?? [];
  const rail: RailItem[] = [
    // Черновики «Поставки с ИИ» — только пока они есть (или раздел уже открыт); готовые к проверке подсвечены.
    ...(drafts.length > 0 || view === "drafts"
      ? [{ value: "drafts" as const, label: "Черновики ИИ", count: drafts.length, hot: drafts.some((d) => d.status === "READY") }]
      : []),
    { value: "open", label: "Едут", count: batches.filter((b) => isOpenStatus(b.status)).length },
    { value: "arrived", label: "Приехали", count: batches.filter((b) => b.status === "ARRIVED").length },
    { value: "cancelled", label: "Отменены", count: batches.filter((b) => b.status === "CANCELLED").length },
    { value: "all", label: "Все", count: batches.length },
    { value: "demand", label: "Что заказать", count: demandQ.data?.length ?? 0, hot: true },
    { value: "suppliers", label: "Поставщики", count: suppliersQ.data?.length },
  ];

  // Глубокая ссылка «?newProduct=id»: открыть форму с этим товаром, один раз.
  useNewProductLink(newProduct, productsQ.data, (seed) => setForm({ seed }));

  const create = () => setForm({ seed: [] });

  return (
    <div className="min-w-0">
      <PageHeader
        title="Поставки"
        subtitle="Что заказали у заводов, что едет и кто его ждёт."
        actions={
          <>
            <Button variant="outline" icon={<Sparkles className="h-4 w-4" />} onClick={() => setStartOpen(true)}>
              Из накладной (ИИ)
            </Button>
            <Button variant="accent" icon={<Plus className="h-4 w-4" />} onClick={create}>
              Новая поставка
            </Button>
          </>
        }
      />
      <div className="lg:flex lg:items-start lg:gap-6">
        <BatchRail items={rail} value={view} onChange={setView} />
        <div className="min-w-0 flex-1">
          {view === "drafts" ? (
            <DraftList onStart={() => setStartOpen(true)} />
          ) : view === "demand" ? (
            <DemandList q={demandQ} onOrder={(rows) => setForm({ seed: rows.map(seedOf) })} />
          ) : view === "suppliers" ? (
            <>
              <div className="mb-3 flex flex-wrap items-center gap-2">
                <span className="min-w-0 flex-1 text-[13px] text-[var(--text-muted)]">Заводы и продавцы, у которых заказываете.</span>
                <Button variant="accent" icon={<Plus className="h-4 w-4" />} onClick={() => setSupplierModal(true)}>
                  Добавить поставщика
                </Button>
              </div>
              <SuppliersList />
            </>
          ) : (
            <BatchList filter={view satisfies BatchFilter} onCreate={create} />
          )}
        </div>
      </div>

      <BatchFormModal
        open={!!form}
        onClose={() => setForm(null)}
        seed={form?.seed}
        preset={form?.preset}
        onSaved={(b) => router.push(`/preorders/${b.id}`)}
        ProductPicker={ProductPickModal}
      />
      <SupplierModal open={supplierModal} onClose={() => setSupplierModal(false)} />
      <StartDraftModal
        open={startOpen}
        onClose={() => setStartOpen(false)}
        onManual={() => {
          setStartOpen(false);
          setAiOpen(true);
        }}
      />
      <SupplyAiModal
        open={aiOpen}
        onClose={() => setAiOpen(false)}
        onReady={(r) => {
          setAiOpen(false);
          setForm(r);
        }}
      />
    </div>
  );
}
