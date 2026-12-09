/**
 * eslint-config-next 16 pulls in eslint-plugin-react-hooks 7, whose "React Compiler" rules flag patterns
 * that the Next 15 config never checked (setState inside an effect, ref reads during render, ...).
 * They are advisory for a codebase that does not use the compiler, and fixing them means rewriting
 * ~100 effects — a behaviour change that does not belong in a dependency upgrade (security fix).
 * rules-of-hooks and exhaustive-deps stay on (see each app's eslint.config.mjs).
 * TODO: enable one rule at a time in a separate task and fix the findings.
 */
export const reactCompilerRulesOff = {
  rules: {
    "react-hooks/set-state-in-effect": "off",
    "react-hooks/refs": "off",
    "react-hooks/immutability": "off",
    "react-hooks/static-components": "off",
    "react-hooks/purity": "off",
    "react-hooks/preserve-manual-memoization": "off",
    "react-hooks/use-memo": "off",
    "react-hooks/globals": "off",
    "react-hooks/error-boundaries": "off",
    "react-hooks/incompatible-library": "off",
    "react-hooks/unsupported-syntax": "off",
    "react-hooks/config": "off",
    "react-hooks/gating": "off",
  },
};
