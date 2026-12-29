"use client";

/** Начало поставки: скрины заказа или первая строка руками. Дальше — экран самой поставки. */
import { ArrowLeft, Keyboard, ScanLine } from "lucide-react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { PageHeader } from "@/components/layout/PageHeader";
import { useApiMutation } from "@shop/ui/mutation";
import { toast } from "@shop/ui/toast";
import { useQueryClient } from "@tanstack/react-query";
import { useFinanceAccess } from "@/features/procurement";
import { suppliesApi } from "../api";
import { supplyKeys } from "../keys";
import { commandKey } from "../lanes";
import { pictures } from "../model/format";
import type { NewLine } from "../model/types";
import { useUploads } from "../queries/uploads";
import { ActionBar } from "./common/ActionBar";
import { LineForm } from "./documents/LineForm";
import { UploadZone } from "./documents/UploadZone";

export function NewSupplyScreen() {
  const router = useRouter();
  const client = useQueryClient();
  const uploads = useUploads(true);
  const [byHand, setByHand] = useState(false);
  // Ключ держится, пока набор скринов тот же: повтор после обрыва связи не создаст вторую поставку.
  const [command, setCommand] = useState({ of: "", key: "" });

  const create = useApiMutation({
    mutationFn: (v: { body: { fileIds: number[] } | { firstLine: NewLine }; key: string }) => suppliesApi.create(v.body, v.key),
    errorFallback: "Не получилось создать поставку",
    onSuccess: (made) => {
      if (!made.changed) {
        toast.info(`Эти скрины уже есть в поставке №${made.id}. Открываем её`);
        // Вторые копии никуда не вошли: останься они ждать, попали бы в следующую поставку.
        uploads.discard();
      }
      void client.invalidateQueries({ queryKey: supplyKeys.lists() });
      router.replace(`/supplies/${made.id}`);
    },
  });
  const send = (body: { fileIds: number[] } | { firstLine: NewLine }) => {
    const of = JSON.stringify(body);
    const key = command.of === of ? command.key : commandKey();
    setCommand({ of, key });
    create.mutate({ body, key });
  };

  const n = uploads.files.length;
  const busy = create.isPending || create.isSuccess;
  return (
    <div className="mx-auto max-w-3xl">
      <Link href="/supplies" className="focusable mb-2 inline-flex min-h-9 items-center gap-1.5 rounded-[var(--r-sm)] text-[13px] text-[var(--text-muted)] hover:text-[var(--text)] pointer-coarse:min-h-11">
        <ArrowLeft className="h-4 w-4" aria-hidden />
        Поставки
      </Link>
      <PageHeader title="Новая поставка" subtitle="Добавьте все скрины одного заказа, прочитаем и сверим с магазином" />
      {byHand ? <ByHand busy={busy} onSubmit={(firstLine) => send({ firstLine })} /> : <UploadZone uploads={uploads} />}
      <button type="button" onClick={() => setByHand(!byHand)} className="focusable mt-3 inline-flex min-h-11 items-center gap-2 rounded-[var(--r-sm)] text-[14px] font-medium text-[var(--accent-hi)]">
        {byHand ? <ScanLine className="h-4 w-4" aria-hidden /> : <Keyboard className="h-4 w-4" aria-hidden />}
        {byHand ? "Прочитать со скринов" : "Скринов нет, введу вручную"}
      </button>
      {!byHand && n > 0 && (
        <ActionBar
          action={uploads.uploading ? "Загружаем скрины" : `Прочитать ${pictures(n)}`}
          note="Прочитаем дважды и сверим числа. Остатки пока не изменятся"
          loading={busy}
          disabled={uploads.uploading}
          onAction={() => send({ fileIds: uploads.files.map((f) => f.id) })}
        />
      )}
    </div>
  );
}

function ByHand({ busy, onSubmit }: { busy: boolean; onSubmit(line: NewLine): void }) {
  const finance = useFinanceAccess();
  return (
    <div className="panel p-4">
      <LineForm documentId={null} finance={finance} submit="Создать поставку" busy={busy} onSubmit={onSubmit} />
      <p className="mt-3 text-[13px] text-[var(--text-muted)]">Остальные строки добавите уже в поставке.</p>
    </div>
  );
}
