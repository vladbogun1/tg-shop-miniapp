"use client";

import dynamic from "next/dynamic";
import { useSearchParams } from "next/navigation";
import { Suspense, useState } from "react";
import { useCompare } from "../store";
import { withChunkStub } from "@shop/ui/chunk-stub";

const Modal = dynamic(() => withChunkStub(import("../ui/CompareModal").then((m) => m.CompareModal)));

/**
 * Loaded when the comparison opens for the first time — or at once when the page address carries
 * `?compare=…` (the modal itself adds those products and opens).
 */
export function CompareModal() {
  return (
    <Suspense fallback={null}>
      <CompareModalLoader />
    </Suspense>
  );
}

/** useSearchParams читает адрес вместе с маршрутизатором; ему нужна граница Suspense. */
function CompareModalLoader() {
  const open = useCompare((s) => s.open);
  const sharedLink = useSearchParams().has("compare");
  const [wanted, setWanted] = useState(false);
  if ((open || sharedLink) && !wanted) setWanted(true);
  return wanted ? <Modal /> : null;
}
