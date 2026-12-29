"use client";

import { useParams } from "next/navigation";
import { Suspense, useEffect, useRef } from "react";
import { QueryState } from "@/components/ui/QueryState";
import { DeskProvider, useDesk, useDeskOf } from "../queries/desk";
import { useSupplyQuery } from "../queries/supplies";
import { useReceiving, useStage } from "../queries/receiving";
import { CenterSpinner } from "@/components/ui/Spinner";
import { CountStep } from "./receiving/CountStep";
import { ReceiptStep } from "./receiving/ReceiptPreview";
import { ReceiveScene } from "./receiving/ReceiveScene";
import { ShipmentStep } from "./receiving/ShipmentStep";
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
      {desk && <DeskProvider value={desk}><Steps /></DeskProvider>}
    </QueryState>
  );
}

/** Этап решает поставка, а место внутри приёмки — адрес. Сцена прихода стоит выше: под ней этап успевает смениться. */
function Steps() {
  const [, setStage] = useStage();
  const receiving = useReceiving(() => setStage("order"));
  const { now } = receiving;
  return (
    <>
      <Step receiving={receiving} />
      {now && <ReceiveScene key={now.plan.token} now={now} onRetry={() => void receiving.receive(now.plan)} onLeave={() => void receiving.leave()} onClose={receiving.close} />}
    </>
  );
}

function Step({ receiving }: { receiving: ReturnType<typeof useReceiving> }) {
  const { view, settling } = useDesk();
  const [stage] = useStage();
  const reviewing = view.phase === "READING" || view.phase === "REVIEW";
  const box = view.boxes.find((b) => b.state === "COUNTING");
  useFromTheTop(reviewing ? "review" : box ? stage : "order");
  if (reviewing) return <ReviewStep />;
  if (stage !== "order" && box) {
    return stage === "count" ? <CountStep key={box.id} box={box} /> : <ReceiptStep key={box.id} box={box} paused={receiving.now !== null} onReceive={(plan) => void receiving.receive(plan)} />;
  }
  if (stage !== "order" && settling) return <CenterSpinner label="Открываем коробку" />;
  return <ShipmentStep undo={receiving.now ? null : receiving.undo} onForget={receiving.forget} />;
}

/** Новый этап начинается сверху; первый показ не трогаем — там прокрутку возвращает браузер. */
function useFromTheTop(place: string) {
  const seen = useRef(place);
  useEffect(() => {
    if (seen.current === place) return;
    seen.current = place;
    window.scrollTo(0, 0);
  }, [place]);
}
