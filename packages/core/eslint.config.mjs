import nextVitals from "eslint-config-next/core-web-vitals";
import nextTs from "eslint-config-next/typescript";
import { reactCompilerRulesOff } from "./eslint/react-compiler-rules.mjs";
import { architectureLimits } from "./eslint/architecture-limits.mjs";
import { frontRules } from "./eslint/front-rules.mjs";


const config = [
  { ignores: ["node_modules/**", "src/api/generated.d.ts", "src/api/error-codes.d.ts"] },
  ...nextVitals,
  ...nextTs,
  reactCompilerRulesOff,
  // A library, not a Next app: there is no pages/ directory for this rule to look at (v16 throws instead of skipping).
  { rules: { "@next/next/no-html-link-for-pages": "off" } },
  { rules: { "@next/next/no-img-element": "off" } },
  ...architectureLimits(),
  // Файлы, ради которых правила существуют (у каждого файла — ровно одна группа: списки не должны пересекаться).
  ...frontRules({
    allow: {
      "no-fetch": ["src/http.ts", "src/fetch-timeout.ts"],
      "money-div-mul-100": ["src/money.ts"],
      "to-fixed": ["src/money.ts"],
      "time-to-locale": ["src/money.ts"],
      "time-new-date": ["src/time.ts"],
      "time-date-now": ["src/time.ts"],
      "time-intl-datetimeformat": ["src/time.ts"],
      "no-web-storage": ["src/storage.ts"],
      "stale-time-literal": ["src/query.ts"],
      "refetch-interval-literal": ["src/query.ts"],
    },
  }),
];

export default config;
