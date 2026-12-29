"use client";

import { useParams } from "next/navigation";
import { Suspense } from "react";
import { QueryState } from "@/components/ui/QueryState";
import { DeskProvider, useDeskOf } from "../queries/desk";
import { useSupplyQuery } from "../queries/supplies";
import { FixedStep } from "./FixedStep";
import { ReviewStep } from "./review/ReviewStep";

/** Одна поставка: экран один, а что на нём — решает её этап. */
export function SupplyScreen() {
  const { id } = useParams<{ id: string }>();
  return (
    <Suspense fallback={null}>
      <Opened key={id} id={id} />
    </Suspense>
  );
}

function Opened({ id }: { id: string }) {
  const supply = useSupplyQuery(id);
  const desk = useDeskOf(id, supply.data);
  return (
    // Сорвалось фоновое обновление — остаётся прочитанное, а не экран ошибки посреди работы.
    <QueryState isLoading={supply.isLoading} isError={supply.isError && !supply.data} error={supply.error} refetch={() => void supply.refetch()} loadingLabel="Открываем поставку">
      {desk && <DeskProvider value={desk}>{desk.view.phase === "READING" || desk.view.phase === "REVIEW" ? <ReviewStep /> : <FixedStep />}</DeskProvider>}
    </QueryState>
  );
}
