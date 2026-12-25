#!/usr/bin/env node
/**
 * Бюджет бандла (docs/ARCHITECTURE-FRONT.md, 2.7.7): First Load JS каждого маршрута Mini App и сайта.
 *
 * После `next build` читает `*_client-reference-manifest.js` из `.next/server/app` и `.next/build-manifest.json` (Turbopack): для маршрута
 * берёт общие чанки корня и чанки страницы и её layout-ов, считает сумму gzip-размеров уникальных файлов
 * (близко к «First Load JS» старого Next). Сравнивает с `scripts/bundle-baseline.txt` (`<приложение> <маршрут> <байт>`).
 *   - маршрут вырос больше чем на 3 %  -> exit 1 (защита производительности на iOS);
 *   - маршрут уменьшился более чем на 3 % -> подсказка понизить baseline;
 *   - маршрут без baseline (новый)       -> сообщение, не падение: добавьте его `--update`.
 *
 *   node scripts/check-bundle.mjs             проверка (после `npm run build`)
 *   node scripts/check-bundle.mjs --update    записать baseline по текущей сборке (только для осознанного изменения)
 */
import fs from "node:fs";
import path from "node:path";
import vm from "node:vm";
import zlib from "node:zlib";
import { fileURLToPath } from "node:url";

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const BASELINE = path.join(ROOT, "scripts/bundle-baseline.txt");
const APPS = ["frontend", "site"];
const TOLERANCE = 0.03;
const MIN_ROUTES = 30;
/**
 * Pages that legitimately have no client chunk of their own (server components only, or Next's service pages).
 * Any other page without one means the scan lost it (the build layout changed) — that must fail, not read as «smaller».
 */
const NO_OWN_CHUNK_OK = new Set(["/_global-error", "/_not-found", "/[locale]/checkout/success/[id]", "/[locale]/[...rest]"]);

/** Все *_client-reference-manifest.js под server/app (Next 16 / Turbopack больше не пишет app-build-manifest.json). */
function findManifests(dir, out = []) {
  for (const e of fs.readdirSync(dir, { withFileTypes: true })) {
    const full = path.join(dir, e.name);
    if (e.isDirectory()) findManifests(full, out);
    else if (e.name.endsWith("page_client-reference-manifest.js")) out.push(full);
  }
  return out;
}

/** Выполняет манифест в песочнице: он кладёт объект в globalThis.__RSC_MANIFEST[<маршрут>/page]. */
function loadClientManifest(file) {
  const sandbox = { globalThis: null, __RSC_MANIFEST: {} };
  sandbox.globalThis = sandbox;
  vm.runInNewContext(fs.readFileSync(file, "utf8"), sandbox);
  return sandbox.__RSC_MANIFEST;
}

/**
 * First Load JS маршрута = общие чанки корня (rootMainFiles) + ВСЕ чанки из entryJSFiles маршрута: страница, её
 * layout-ы, а также error / not-found / global-error / template — они клиентские и подключаются к первой загрузке
 * вместе с деревом (раньше их не считали, и бюджет занижался: /_not-found 137 kB вместо 181 kB). Сумма gzip
 * уникальных файлов. Возвращает route -> { bytes, ownChunk }: ownChunk=false, если у страницы не нашлось собственного чанка.
 */
export function routeSizes(app, root = ROOT) {
  const next = path.join(root, app, ".next");
  const serverApp = path.join(next, "server", "app");
  if (!fs.existsSync(serverApp)) throw new Error(`${app}: нет ${path.relative(root, serverApp)} — сначала npm run build -w ${app}`);
  const rootMain = JSON.parse(fs.readFileSync(path.join(next, "build-manifest.json"), "utf8")).rootMainFiles ?? [];
  const gzip = new Map();
  const size = (file) => {
    if (!gzip.has(file)) gzip.set(file, zlib.gzipSync(fs.readFileSync(path.join(next, file)), { level: 9 }).length);
    return gzip.get(file);
  };
  const result = new Map();
  for (const file of findManifests(serverApp)) {
    for (const [key, manifest] of Object.entries(loadClientManifest(file))) {
      if (!key.endsWith("/page")) continue;
      const route = key.slice(0, -"/page".length) || "/";
      const files = new Set(rootMain);
      let ownChunk = false;
      for (const [entry, list] of Object.entries(manifest.entryJSFiles ?? {})) {
        const own = entry === `[project]/${app}/app${key}`;
        for (const f of list) {
          if (typeof f !== "string" || !f.endsWith(".js")) continue;
          files.add(f.replace(/^\/_next\//, ""));
          if (own) ownChunk = true;
        }
      }
      result.set(route, { bytes: [...files].reduce((sum, f) => sum + size(f), 0), ownChunk });
    }
  }
  return result;
}

function readBaseline() {
  const map = new Map();
  if (!fs.existsSync(BASELINE)) return map;
  for (const raw of fs.readFileSync(BASELINE, "utf8").split(/\r?\n/)) {
    const line = raw.trim();
    if (!line || line.startsWith("#")) continue;
    const [app, route, bytes] = line.split(/\s+/);
    map.set(`${app} ${route}`, Number(bytes));
  }
  return map;
}

/**
 * Сравнение сборки с baseline. Падение (grown / missing / noChunk) — не «бандл уменьшился»:
 * пропавший маршрут или страница без чанка значат, что сборка прочитана неверно или маршрут потерян.
 */
export function judge(current, baseline) {
  const out = { grown: [], shrunk: [], fresh: [], missing: [], noChunk: [] };
  for (const [key, { bytes, ownChunk }] of current) {
    const route = key.slice(key.indexOf(" ") + 1);
    if (!ownChunk && !NO_OWN_CHUNK_OK.has(route)) out.noChunk.push(key);
    const base = baseline.get(key);
    if (base === undefined) {
      out.fresh.push(key);
      continue;
    }
    if (bytes > base * (1 + TOLERANCE)) out.grown.push(key);
    else if (bytes < base * (1 - TOLERANCE)) out.shrunk.push(key);
  }
  for (const key of baseline.keys()) if (!current.has(key)) out.missing.push(key);
  return out;
}

const kb = (n) => `${(n / 1024).toFixed(1)} kB`;

function main() {
  const update = process.argv.includes("--update");
  const current = new Map();
  for (const app of APPS) for (const [route, info] of routeSizes(app)) current.set(`${app} ${route}`, info);
  // A scan that finds a handful of routes has lost the build layout (it happened once with Turbopack): do not pass silently.
  if (current.size < MIN_ROUTES) throw new Error(`найдено маршрутов: ${current.size} (< ${MIN_ROUTES}) — раскладка сборки изменилась, чините скрипт`);
  console.log(`Просмотрено маршрутов: ${current.size}`);

  if (update) {
    const lines = [...current].sort(([a], [b]) => a.localeCompare(b)).map(([k, v]) => `${k} ${v.bytes}`);
    fs.writeFileSync(
      BASELINE,
      ["# First Load JS (gzip, байт) по маршрутам: <приложение> <маршрут> <байт>. Рост > 3 % валит CI (scripts/check-bundle.mjs).", ...lines].join("\n") + "\n",
    );
    console.log(`bundle baseline записан: ${lines.length} маршрутов`);
    return;
  }

  const baseline = readBaseline();
  const verdict = judge(current, baseline);
  console.log("Бюджет бандла: First Load JS (gzip) по маршрутам, допуск +3 %");
  for (const [key, { bytes }] of [...current].sort(([x], [y]) => x.localeCompare(y))) {
    const base = baseline.get(key);
    if (base === undefined) {
      console.log(`  ${key.padEnd(52)} ${kb(bytes).padStart(10)}  (нет в baseline)`);
      continue;
    }
    const delta = ((bytes - base) / base) * 100;
    console.log(`  ${key.padEnd(52)} ${kb(bytes).padStart(10)}  baseline ${kb(base).padStart(9)}  ${delta >= 0 ? "+" : ""}${delta.toFixed(1)} %`);
  }
  if (verdict.fresh.length > 0) console.log(`\nНовые маршруты без бюджета (добавьте: node scripts/check-bundle.mjs --update): ${verdict.fresh.join(", ")}`);
  if (verdict.shrunk.length > 0) console.log(`\nБандл уменьшился — понизьте baseline (--update):\n  ${verdict.shrunk.join("\n  ")}`);
  const errors = [];
  if (verdict.grown.length > 0) errors.push(`БАНДЛ вырос больше чем на 3 %:\n  ${verdict.grown.join("\n  ")}`);
  if (verdict.missing.length > 0) errors.push(`Маршрут из baseline не найден в сборке (потерян или скрипт не прочитал сборку; если удалён намеренно — --update):\n  ${verdict.missing.join("\n  ")}`);
  if (verdict.noChunk.length > 0) errors.push(`У страницы не найден собственный чанк (раскладка сборки изменилась?):\n  ${verdict.noChunk.join("\n  ")}`);
  if (errors.length > 0) {
    console.error("\n" + errors.join("\n\n"));
    process.exit(1);
  }
  console.log("\nБюджет бандла OK.");
}

// by real path: via a junction/symlink argv[1] differs from import.meta.url (the gate would silently do nothing)
const isMain = (() => {
  try {
    return !!process.argv[1] && fs.realpathSync(process.argv[1]) === fs.realpathSync(fileURLToPath(import.meta.url));
  } catch {
    return false;
  }
})();
if (isMain) {
  try {
    main();
  } catch (e) {
    console.error(e.message);
    process.exit(1);
  }
}
