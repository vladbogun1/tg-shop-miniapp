"use client";

import { useState } from "react";
import { useDesk } from "../queries/desk";
import { StuckEdits } from "./common/StuckEdits";
import { SupplyHeader } from "./common/SupplyHeader";
import { OriginalViewer, type OriginalAt } from "./documents/OriginalViewer";
import type { PairActions } from "./ledger/pair-actions";
import { PairLedger } from "./ledger/PairLedger";

/** Зафиксированный заказ: те же пары, но уже без правок сверки. */
export function FixedStep() {
  const { pairs } = useDesk();
  const [original, setOriginal] = useState<OriginalAt | null>(null);
  const nothing = () => undefined;
  const actions: PairActions = {
    onAsk: nothing,
    onPick: nothing,
    onCard: nothing,
    onOriginal: (p) => {
      const place = p.position.places[0];
      if (place) setOriginal(place);
    },
  };
  return (
    <>
      <SupplyHeader />
      <StuckEdits />
      <PairLedger pairs={pairs} actions={actions} />
      {original && <OriginalViewer at={original} onClose={() => setOriginal(null)} />}
    </>
  );
}
