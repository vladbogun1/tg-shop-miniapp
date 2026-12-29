"use client";

/** Адрес прежнего экрана партии или черновика (закладка, старое уведомление): открывает ту же поставку в новом разделе. */
import { useQuery } from "@tanstack/react-query";
import Link from "next/link";
import { useParams, useRouter } from "next/navigation";
import { useEffect } from "react";
import { EmptyState } from "@/components/ui/EmptyState";
import { QueryState } from "@/components/ui/QueryState";
import { hasErrorCode } from "@shop/core/errors";
import { PackageSearch } from "lucide-react";
import { suppliesApi } from "../api";
import { supplyKeys } from "../keys";

export function FormerSupply({ kind }: { kind: "draftId" | "batchId" }) {
  const { id } = useParams<{ id: string }>();
  const router = useRouter();
  const known = /^\d{1,18}$/.test(id);
  const found = useQuery({ queryKey: supplyKeys.former(kind, id), queryFn: () => suppliesApi.resolve({ [kind]: id }), enabled: known, retry: false });
  const to = found.data?.id;
  useEffect(() => {
    if (to) router.replace(`/supplies/${to}`);
  }, [to, router]);
  if (!known || hasErrorCode(found.error, "NOT_FOUND")) {
    return (
      <EmptyState
        icon={PackageSearch}
        title="Этой поставки больше нет"
        description="Её удалили или объединили с другой."
        action={
          <Link href="/supplies" className="focusable inline-flex min-h-11 items-center rounded-[var(--r-sm)] font-medium text-[var(--accent-hi)]">
            Все поставки
          </Link>
        }
      />
    );
  }
  return (
    <QueryState isLoading={!found.isError} isError={found.isError} error={found.error} refetch={() => void found.refetch()} loadingLabel="Открываем поставку">
      {null}
    </QueryState>
  );
}
