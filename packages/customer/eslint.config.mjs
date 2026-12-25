import nextVitals from "eslint-config-next/core-web-vitals";
import nextTs from "eslint-config-next/typescript";
import { architectureLimits } from "../core/eslint/architecture-limits.mjs";
import { frontRules } from "../core/eslint/front-rules.mjs";


// Новый пакет: без списка исключений по размеру — лимиты (400 строк, complexity 15, depth 4) действуют для всех файлов.
const config = [
  { ignores: ["node_modules/**"] },
  ...nextVitals,
  ...nextTs,
  // Правила React Compiler (set-state-in-effect, refs) включены из eslint-config-next; exhaustive-deps — ошибка, как в приложениях.
  { rules: { "react-hooks/exhaustive-deps": "error" } },
  // A library, not a Next app: there is no pages/ directory for this rule to look at (v16 throws instead of skipping).
  { rules: { "@next/next/no-html-link-for-pages": "off" } },
  ...architectureLimits(),
  // Журнал событий шлёт пачки через fetch с keepalive на закрытии вкладки — клиент core/http для этого не годится.
  ...frontRules({ allow: { "no-fetch": ["src/analytics/engine.ts"] } }),
];

export default config;
