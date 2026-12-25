"use client";

/**
 * Attribute editor (a characteristic of a category, or a global one): labels ru/uk/en, key (latin
 * snake_case, auto-transliterated from the Russian label, locked once products use it), type,
 * units, group, storefront flags, facet buckets for numbers, the option list for enum/multi with
 * aliases, and a hint for the AI. Removing an option products use offers «объединить с…»
 * (rewrites their specs to another option) or a forced delete.
 */
import { Check } from "lucide-react";
import { useCallback, useMemo, useState } from "react";
import { useOnChange } from "@shop/ui/use-on-change";
import { Button } from "@shop/ui/admin-button";
import { Modal } from "@shop/ui/overlay";
import { Textarea } from "@/components/ui/Textarea";
import {
  buildAttributeBody,
  bucketErrorsOf,
  isChoiceType,
  keyErrorOf,
  optionErrorsOf,
  toDraft,
  type Draft,
} from "../../model/attribute-draft";
import { keyFromLabel } from "../../model/identifiers";
import type { AdminSpecAttribute, AdminSpecGroup } from "../../model/types";
import { plural, productsWord } from "../../model/words";
import { useSaveAttribute } from "../../queries";
import { AttributeFlags } from "./AttributeFlags";
import { AttributeLabels } from "./AttributeLabels";
import { AttributeUnits } from "./AttributeUnits";
import { BucketsEditor } from "./BucketsEditor";
import { OptionsEditor } from "./OptionsEditor";
import { useOptionEditing } from "./use-option-editing";

function defaultGroupKey(sorted: AdminSpecGroup[]): string {
  return sorted.find((g) => g.key === "main")?.key ?? sorted[0]?.key ?? "main";
}

function scopeLabel(attribute: AdminSpecAttribute | null, categoryId: string | null, categoryName: string): string {
  return categoryId || attribute?.categoryId ? `Категория «${categoryName}»` : "Глобальная — во всех категориях";
}

const hasMissingLabels = (d: Draft) => !d.labelRu.trim() || !d.labelUk.trim() || !d.labelEn.trim();

interface FooterProps {
  scope: string;
  isNew: boolean;
  saving: boolean;
  canSave: boolean;
  onClose: () => void;
  onSave: () => void;
}

function AttributeFooter({ scope, isNew, saving, canSave, onClose, onSave }: FooterProps) {
  return (
    <div className="flex w-full flex-wrap items-center justify-between gap-2">
      <span className="text-[12px] text-[var(--text-faint)]">{scope}</span>
      <div className="flex gap-2">
        <Button variant="ghost" onClick={onClose} disabled={saving}>
          Отмена
        </Button>
        <Button variant="accent" loading={saving} disabled={!canSave} icon={<Check className="h-4 w-4" />} onClick={onSave}>
          {isNew ? "Добавить" : "Сохранить"}
        </Button>
      </div>
    </div>
  );
}

function AttributeNotes({ labelsMissing, d, used }: { labelsMissing: boolean; d: Draft; used: number }) {
  const anyLabel = !!(d.labelRu || d.labelUk || d.labelEn);
  return (
    <>
      {labelsMissing && anyLabel && <p className="text-[12px] text-[var(--text-faint)]">Нужны подписи на трёх языках.</p>}
      {used > 0 && (
        <p className="text-[12px] text-[var(--text-faint)]">
          Заполнена в {productsWord(used)}. Удаление характеристики вычистит её из {plural(used, "этого товара", "этих товаров", "этих товаров")}.
        </p>
      )}
    </>
  );
}

const NEW_ATTRIBUTE = "new";

/** Свежий черновик и его снимок для «есть несохранённые правки». */
function freshDraft(attribute: AdminSpecAttribute | null, defaultGroup: string): { d: Draft; initial: string } {
  const d = toDraft(attribute, defaultGroup);
  return { d, initial: JSON.stringify(d) };
}

export function AttributeDialog({
  open,
  attribute,
  categoryId,
  categoryName,
  groups,
  takenKeys,
  highlightOthers,
  onClose,
}: {
  open: boolean;
  /** null = new attribute. */
  attribute: AdminSpecAttribute | null;
  /** Where a new attribute is created; null = global. */
  categoryId: string | null;
  categoryName: string;
  groups: AdminSpecGroup[];
  /** Keys already used on the category path (globals, parent, siblings of this one). */
  takenKeys: string[];
  /** How many OTHER attributes of the category path are «на карточке товара». */
  highlightOthers: number;
  onClose: () => void;
}) {
  const saveAttribute = useSaveAttribute();
  const sortedGroups = useMemo(() => [...groups].sort((a, b) => a.sort - b.sort), [groups]);
  const defaultGroup = defaultGroupKey(sortedGroups);
  // The draft is rebuilt when the dialog opens or the attribute changes — not when the groups list loads.
  const [{ d, initial }, setDraftState] = useState(() => freshDraft(attribute, defaultGroup));
  const setD = useCallback((f: (p: Draft) => Draft) => setDraftState((s) => ({ ...s, d: f(s.d) })), []);
  const [saving, setSaving] = useState(false);
  useOnChange(open ? (attribute ?? NEW_ATTRIBUTE) : null, (src) => {
    if (src !== null) setDraftState(freshDraft(attribute, defaultGroup));
  });

  const used = attribute?.usedCount ?? 0;
  const opt = useOptionEditing(open, attribute, d, setD, used);
  const locked = !!attribute && used > 0;
  const dirty = open && JSON.stringify(d) !== initial;

  const set = <K extends keyof Draft>(k: K, v: Draft[K]) => setD((p) => ({ ...p, [k]: v }));

  // Key follows the Russian label until it is edited by hand.
  function setLabelRu(v: string) {
    setD((p) => ({ ...p, labelRu: v, key: p.keyTouched ? p.key : keyFromLabel(v) }));
  }

  const keyError = keyErrorOf(d, attribute, takenKeys);
  const optionErrors = useMemo(() => optionErrorsOf(d), [d]);
  const bucketErrors = useMemo(() => bucketErrorsOf(d), [d]);
  const labelsMissing = hasMissingLabels(d);
  const canSave = !labelsMissing && !keyError && optionErrors.length === 0 && bucketErrors.length === 0;

  async function save() {
    if (!canSave) return;
    setSaving(true);
    try {
      const ok = await saveAttribute({
        attribute,
        body: buildAttributeBody(d, attribute, categoryId),
        force: opt.forcedRemovals.length > 0,
      });
      if (ok) onClose();
    } finally {
      setSaving(false);
    }
  }

  return (
    <Modal
      open={open}
      onClose={onClose}
      size="lg"
      closeOnBackdrop={false}
      dirty={dirty}
      title={attribute ? `Характеристика · ${attribute.labelRu}` : "Новая характеристика"}
      footer={
        <AttributeFooter
          scope={scopeLabel(attribute, categoryId, categoryName)}
          isNew={!attribute}
          saving={saving}
          canSave={canSave}
          onClose={onClose}
          onSave={save}
        />
      }
    >
      <div className="flex flex-col gap-5">
        <AttributeLabels
          d={d}
          attribute={attribute}
          sortedGroups={sortedGroups}
          used={used}
          keyLocked={locked}
          typeLocked={locked}
          keyError={keyError}
          set={set}
          setD={setD}
          setLabelRu={setLabelRu}
        />
        <AttributeUnits d={d} set={set} />
        <AttributeFlags d={d} highlightOthers={highlightOthers} set={set} />
        {d.type === "number" && <BucketsEditor d={d} errors={bucketErrors} setD={setD} />}
        {isChoiceType(d.type) && <OptionsEditor d={d} used={used} errors={optionErrors} setD={setD} opt={opt} />}

        <Textarea
          label="Подсказка для ИИ"
          rows={2}
          value={d.hint}
          onChange={(e) => set("hint", e.target.value)}
          placeholder="Как заполнять: «без учёта кабеля; „57 ± 3 г“ → 57»"
          hint="Попадает в промпт «Карточек». На витрине не показывается."
        />
        <AttributeNotes labelsMissing={labelsMissing} d={d} used={attribute ? used : 0} />
      </div>
    </Modal>
  );
}
