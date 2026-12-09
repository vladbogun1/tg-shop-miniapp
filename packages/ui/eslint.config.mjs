import nextVitals from "eslint-config-next/core-web-vitals";
import nextTs from "eslint-config-next/typescript";
import { reactCompilerRulesOff } from "../core/eslint/react-compiler-rules.mjs";
import { architectureLimits } from "../core/eslint/architecture-limits.mjs";
import { frontRules } from "../core/eslint/front-rules.mjs";


const config = [
  { ignores: ["node_modules/**"] },
  ...nextVitals,
  ...nextTs,
  reactCompilerRulesOff,
  // A library, not a Next app: there is no pages/ directory for this rule to look at (v16 throws instead of skipping).
  { rules: { "@next/next/no-html-link-for-pages": "off" } },
  { rules: { "@next/next/no-img-element": "off" } },
  ...architectureLimits(),
  ...frontRules({}),
  // Хуки: зависимости эффектов — честно, без eslint-disable (храповик обнулён).
  // files: the plugin comes from eslint-config-next for these globs only (not for postcss/*.cjs)
  { files: ["**/*.{js,jsx,mjs,ts,tsx}"], rules: { "react-hooks/exhaustive-deps": "error" } },
];

export default config;
