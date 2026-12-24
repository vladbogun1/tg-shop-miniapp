
/**
 * eslint-config-next 16 pulls in eslint-plugin-react-hooks 7, whose "React Compiler" rules flag patterns
 * that the Next 15 config never checked. Eleven of the thirteen are on and clean (or fixed).
 *
 * Two stay off until the owner decides how to treat them — rewriting the effects is a behaviour change that does not
 * belong in a dependency upgrade (count on the Next 16 merge, 2026-12-25):
 *  - set-state-in-effect: 108 findings (customer 3, frontend 15, frontend-admin 71, site 19) — mostly the
 *    `useEffect(() => setMounted(true), [])` idiom and state restored from storage after hydration; a few are
 *    loops that could be derived values;
 *  - refs: 87 findings (customer 2, frontend-admin 43, site 42) — mostly «ref.current» read in render for
 *    measurements and callbacks-in-refs; three of them were real hazards and are fixed (PresenceLayer,
 *    PaymentSettingsScreen, use-draft-edit).
 * rules-of-hooks and exhaustive-deps stay on (see each app's eslint.config.mjs).
 */
export const reactCompilerRulesOff = {
  rules: {
    "react-hooks/set-state-in-effect": "off",
    "react-hooks/refs": "off",
  },
};
