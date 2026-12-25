"use client";

/**
 * Category dialog: «Основное» (name, slug, parent, menu, tile art), «SEO» (the category page,
 * Russian source) and «Характеристики» (the attribute schema: inherited from the parent / global
 * ones greyed out, own ones editable and sortable; saved one by one, right away).
 */
import { Check } from "lucide-react";
import { useLayoutEffect, useState } from "react";
import { useOnChange } from "@shop/ui/use-on-change";
import { Button } from "@shop/ui/admin-button";
import { useForm } from "@shop/ui/form";
import { Modal } from "@shop/ui/overlay";
import { Tabs } from "@/components/ui/Tabs";
import {
  buildCategoryBody,
  nextSortOrder,
  SEO_SOURCE_KEYS,
  toForm,
  type Form,
} from "../../model/category-form";
import { isLeaf } from "../../model/tree";
import type { AdminCategory } from "../../model/types";
import { useSaveCategory, useSpecAttributesQuery } from "../../queries";
import { CategoryMainTab } from "./CategoryMainTab";
import { CategorySeoTab } from "./CategorySeoTab";
import { CategorySpecsTab } from "./CategorySpecsTab";
import { CategoryParcelSize } from "@/features/delivery";

export type CategoryTab = "main" | "seo" | "specs" | "parcel";

function dialogTitle(category: AdminCategory | null, parentId: string): string {
  if (category) return `Категория · ${category.name}`;
  return parentId ? "Новая подкатегория" : "Новая категория";
}

interface FooterProps {
  tab: CategoryTab;
  category: AdminCategory | null;
  dirty: boolean;
  saving: boolean;
  canSave: boolean;
  onClose: () => void;
  onSave: () => void;
}

function footerHint(tab: CategoryTab, category: AdminCategory | null): string {
  if (tab === "specs") return "Характеристики сохраняются сразу";
  if (tab === "parcel") return "Размер сохраняется своей кнопкой";
  return category ? `/catalog/${category.slug}` : "";
}

function CategoryFooter({ tab, category, dirty, saving, canSave, onClose, onSave }: FooterProps) {
  return (
    <div className="flex w-full flex-wrap items-center justify-between gap-2">
      <span className="min-w-0 truncate text-[12px] text-[var(--text-faint)]">{footerHint(tab, category)}</span>
      <div className="flex gap-2">
        <Button variant="ghost" onClick={onClose} disabled={saving}>
          {category && !dirty ? "Закрыть" : "Отмена"}
        </Button>
        {tab !== "specs" && tab !== "parcel" && (
          <Button
            variant="accent"
            loading={saving}
            disabled={!canSave || (!!category && !dirty)}
            icon={<Check className="h-4 w-4" />}
            onClick={onSave}
          >
            {category ? "Сохранить" : "Создать"}
          </Button>
        )}
      </div>
    </div>
  );
}

/** Вкладка диалога: стартовая при каждом открытии и при переходе к другой категории (правки той же категории её не трогают). */
function useStartTab(open: boolean, category: AdminCategory | null, presetParentId: string | null, initialTab: CategoryTab) {
  const start = category ? initialTab : "main";
  const [tab, setTab] = useState<CategoryTab>(open ? start : "main");
  useOnChange(open ? `${category?.id ?? "new"}|${presetParentId ?? ""}|${initialTab}` : null, (src) => {
    if (src !== null) setTab(start);
  });
  return [tab, setTab] as const;
}

export function CategoryDialog({
  open,
  category,
  presetParentId,
  categories,
  initialTab = "main",
  onClose,
}: {
  open: boolean;
  /** null = new category. */
  category: AdminCategory | null;
  /** New subcategory of this root. */
  presetParentId: string | null;
  categories: AdminCategory[];
  initialTab?: CategoryTab;
  onClose: () => void;
}) {
  const [tab, setTab] = useStartTab(open, category, presetParentId, initialTab);
  const form = useForm<Form>({ defaultValues: toForm(category, presetParentId) });
  const f = form.watch() as Form;
  const set = <K extends keyof Form>(k: K, v: Form[K]) => form.setValue(k, v as never, { shouldDirty: true });
  const { reset } = form;
  const saveCategory = useSaveCategory();
  const saving = saveCategory.isPending;
  const attrsQ = useSpecAttributesQuery(category?.id, open && !!category);

  useLayoutEffect(() => {
    if (!open) return;
    reset(toForm(category, presetParentId));
  }, [open, category, presetParentId, reset]);

  const dirty = open && form.formState.isDirty;

  const hasChildren = !!category && !isLeaf(categories, category.id);
  const seoSourceChanged =
    !!category && SEO_SOURCE_KEYS.some((k) => f[k].trim() !== (category[k] ?? "").trim());

  function save() {
    if (!f.name.trim()) {
      setTab("main");
      return;
    }
    const body = buildCategoryBody(f, !!category);
    saveCategory.mutate(
      { id: category?.id, body: category ? body : { ...body, sortOrder: nextSortOrder(categories, f.parentId) } },
      {
        onSuccess: () => {
          reset(f);
          if (!category) onClose();
        },
      }
    );
  }

  return (
    <Modal
      open={open}
      onClose={onClose}
      size="lg"
      fixedHeight
      closeOnBackdrop={false}
      dirty={dirty}
      title={dialogTitle(category, f.parentId)}
      footer={
        <CategoryFooter
          tab={tab}
          category={category}
          dirty={dirty}
          saving={saving}
          canSave={!!f.name.trim()}
          onClose={onClose}
          onSave={save}
        />
      }
    >
      <Tabs<CategoryTab>
        className="-mt-1 mb-4"
        value={tab}
        onChange={setTab}
        items={[
          { value: "main", label: "Основное" },
          { value: "seo", label: "SEO" },
          { value: "specs", label: "Характеристики", count: category ? attrsQ.data?.length : undefined },
          // Размер посылки есть только у сохранённой категории.
          ...(category ? [{ value: "parcel" as const, label: "Посылка" }] : []),
        ]}
      />

      {/* Plain div + CSS fade (see .tab-in in globals.css): a keyed framer element here left the
          Modal's exit unfinished after a tab switch, and an invisible dialog swallowed clicks. */}
      <div key={tab} className="tab-in">
        {tab === "main" && (
          <CategoryMainTab f={f} set={set} category={category} categories={categories} hasChildren={hasChildren} onEnter={save} />
        )}
        {tab === "seo" && <CategorySeoTab f={f} set={set} seoSourceChanged={seoSourceChanged} />}
        {tab === "specs" && <CategorySpecsTab open={open} category={category} categories={categories} hasChildren={hasChildren} />}
        {tab === "parcel" && category && <CategoryParcelSize categoryId={category.id} />}
      </div>
    </Modal>
  );
}
