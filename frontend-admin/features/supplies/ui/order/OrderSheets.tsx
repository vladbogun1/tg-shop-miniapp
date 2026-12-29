"use client";

/** Все шторки действий с заказом. Экран хранит только то, какая из них открыта. */
import type { LineStep, OrderStep } from "../../model/order";
import { useDesk } from "../../queries/desk";
import { JoinSheet, ReopenSheet, TakeBackSheet } from "./BackSheets";
import { CancelSheet } from "./CancelSheet";
import { CopySheet } from "./CopySheet";
import { MergeSheet } from "./MergeSheet";
import { MoveSheet } from "./MoveSheet";
import { PreorderSheet } from "./PreorderSheet";
import { QueueSheet } from "./QueueSheet";
import { SplitSheet } from "./SplitSheet";
import { TermSheet } from "./TermSheet";

/** `line` — действие начали со строки. */
export type OrderSheet = { step: OrderStep | "QUEUE" } | { step: LineStep; line: string };

export function OrderSheets({ sheet, onOpen, onClose }: { sheet: OrderSheet | null; onOpen(sheet: OrderSheet): void; onClose(): void }) {
  const { view } = useDesk();
  if (!sheet) return null;
  if ("line" in sheet) return <LineSheets sheet={sheet} onClose={onClose} />;
  switch (sheet.step) {
    case "TERM":
      return <TermSheet onClose={onClose} />;
    case "PREORDER":
      return view.preorder && <PreorderSheet now={view.preorder} onTerm={() => onOpen({ step: "TERM" })} onQueue={() => onOpen({ step: "QUEUE" })} onClose={onClose} />;
    case "QUEUE":
      return <QueueSheet onClose={onClose} />;
    case "MOVE":
      return <MoveSheet line={null} onClose={onClose} />;
    case "MERGE":
      return <MergeSheet onClose={onClose} />;
    case "COPY":
      return <CopySheet onClose={onClose} />;
    case "CANCEL":
      return <CancelSheet lineIds={[]} onClose={onClose} />;
    case "REOPEN":
      return <ReopenSheet onClose={onClose} />;
  }
}

function LineSheets({ sheet, onClose }: { sheet: { step: LineStep; line: string }; onClose(): void }) {
  const { pairs } = useDesk();
  const pair = pairs.find((p) => p.position.id === sheet.line);
  if (sheet.step === "MOVE") return <MoveSheet line={sheet.line} onClose={onClose} />;
  if (sheet.step === "CANCEL") return <CancelSheet lineIds={[sheet.line]} onClose={onClose} />;
  // Строка исчезает со страницы, как только команда прошла.
  if (!pair) return null;
  if (sheet.step === "SPLIT") return <SplitSheet pair={pair} onClose={onClose} />;
  if (sheet.step === "JOIN") return <JoinSheet pair={pair} onClose={onClose} />;
  return pair.position.cameFrom === null ? null : <TakeBackSheet pair={pair} source={pair.position.cameFrom} onClose={onClose} />;
}
