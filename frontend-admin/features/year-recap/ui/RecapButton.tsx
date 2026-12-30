"use client";

import { Sparkles } from "lucide-react";
import { useState } from "react";
import { RECAP_YEAR, useRecapAvailable } from "../queries";
import { markRecapSeen } from "../seen";
import { RecapOverlay } from "./RecapOverlay";

/** Постоянный вход в итоги из «Метрик»; у кого итогов нет — кнопки нет. */
export function RecapButton() {
  const available = useRecapAvailable();
  const [open, setOpen] = useState(false);
  if (!available) return null;
  return (
    <>
      <button
        type="button"
        onClick={() => {
          markRecapSeen();
          setOpen(true);
        }}
        className="nb-press nb-accent inline-flex min-h-11 items-center gap-2 px-4 text-[13px] font-semibold"
      >
        <Sparkles className="h-4 w-4" aria-hidden />
        Итоги года {RECAP_YEAR}
      </button>
      {open && <RecapOverlay onClose={() => setOpen(false)} />}
    </>
  );
}
