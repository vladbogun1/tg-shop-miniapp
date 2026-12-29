import type { Pair } from "../../model/ledger";

/** Что экран умеет открыть по нажатию на пару. */
export interface PairActions {
  onAsk(questionId: string): void;
  onPick(pair: Pair): void;
  onOriginal(pair: Pair): void;
  onCard(pair: Pair): void;
  /** Поправить уже зафиксированное; нет — экран этого не умеет. */
  onCorrect?(pair: Pair): void;
}
