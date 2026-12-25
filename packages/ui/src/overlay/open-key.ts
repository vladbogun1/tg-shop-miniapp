/**
 * The «opening number» of an overlay, the key of its PresenceLayer: grows by one on every closed → open flip. Pure
 * (state in, state out) so the hook can keep it in React state instead of refs mutated during render — an interrupted
 * render must not leave a half-counted opening behind.
 */
export interface OpenKeyState {
  session: number;
  open: boolean;
}

export const OPEN_KEY_INITIAL: OpenKeyState = { session: 0, open: false };

/** Returns the same object when nothing changed (so the caller can tell whether to set state). */
export function nextOpenKey(state: OpenKeyState, open: boolean): OpenKeyState {
  if (state.open === open) return state;
  return { session: open ? state.session + 1 : state.session, open };
}
