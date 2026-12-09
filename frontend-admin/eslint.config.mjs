import nextVitals from "eslint-config-next/core-web-vitals";
import nextTs from "eslint-config-next/typescript";
import { reactCompilerRulesOff } from "../packages/core/eslint/react-compiler-rules.mjs";
import { architectureLimits } from "../packages/core/eslint/architecture-limits.mjs";
import { frontRules } from "../packages/core/eslint/front-rules.mjs";

const ALLOW_RAW = ["next.config.ts", "public/sw.js", "lib/session.ts", "features/procurement/api.ts", "features/delivery/api.ts"];

/**
 * Lint was configured as `next lint` with no config file at all, so it never ran.
 * Flat config + next/core-web-vitals is what Next 16 expects.
 */
const config = [
  { ignores: [".next/**", "node_modules/**", "next-env.d.ts"] },
  ...nextVitals,
  ...nextTs,
  reactCompilerRulesOff,
  {
    rules: {
      // The custom <Image> builds imgproxy URLs itself; next/image cannot.
      "@next/next/no-img-element": "off",
    },
  },
  // Size/complexity limits: error everywhere (no exceptions list).
  ...architectureLimits(),
  // Единые способы и совместимость браузеров: счётные правила и запреты — error (храповик обнулён, baseline пуст).
  ...frontRules({
    customer: false,
    compat: false,
    allow: {
      // Списки у правил одинаковые намеренно: frontRules склеивает правила только с равным списком файлов,
      // иначе второй блок для sw.js снова включил бы правило, исключённое в первом.
      // time-date-now: next.config.ts и sw.js (обычный JS, core/time недоступен).
      // no-fetch: sw.js (нет HttpClient), lib/session.ts (выход с keepalive и тихое обновление токена, ошибка не разлогинивает),
      // features/procurement/api.ts и features/delivery/api.ts (скачивание файлов / PDF этикеток НП с токеном через blob;
      // HttpClient разбирает только JSON, а этикеткам нужны заголовки X-Labels-Count / X-Dry-Run / X-Labels-Skipped).
      "time-date-now": ALLOW_RAW,
      "no-fetch": ALLOW_RAW,
    },
  }),
  // Хуки: зависимости эффектов — честно, без eslint-disable (храповик обнулён).
  { rules: { "react-hooks/exhaustive-deps": "error" } },
];

export default config;
