/**
 * How an error screen hands a crash to the journal (`@shop/customer/analytics/engine` registers as the sink).
 *
 * A module of its own on purpose: error screens import only this — a few lines — so their chunk,
 * which every page loads, does not grow by the whole error-description code.
 *
 * Crashes announced before the journal has started wait here: in the Mini App the journal starts in
 * an effect of `Providers`, a parent of the error boundary, and React runs the child's effect first —
 * so a page that crashes on its very first render announces before anyone listens.
 */
type Sink = (error: unknown, kind: string) => void;

let sink: Sink | null = null;
const waiting: Array<[unknown, string]> = [];

/** Hands a caught crash (`kind`: "boundary" / "global") to the journal, now or once it starts. */
export function announceCaught(error: unknown, kind: string): void {
  try {
    if (sink) sink(error, kind);
    else if (waiting.length < 5) waiting.push([error, kind]);
  } catch {
    /* the journal must never break the error screen */
  }
}

/** The journal registers here when it starts (null when it stops) and takes what waited for it. */
export function setCaughtSink(next: Sink | null): void {
  sink = next;
  if (next) for (const [error, kind] of waiting.splice(0)) announceCaught(error, kind);
}
