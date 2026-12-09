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
 * First Load JS маршрута = общие чанки корня (rootMainFiles) + чанки страницы и её layout-ов из entryJSFiles
 * (без error / not-found / global-error — они не грузятся на обычном просмотре). Сумма gzip уникальных файлов.
 */
function routeSizes(app) {
  const next = path.join(ROOT, app, ".next");
  const serverApp = path.join(next, "server", "app");
  if (!fs.existsSync(serverApp)) throw new Error(`${app}: нет ${path.relative(ROOT, serverApp)} — сначала npm run build -w ${app}`);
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
      for (const [entry, list] of Object.entries(manifest.entryJSFiles ?? {})) {
        if (entry !== `[project]/${app}/app${key}` && !entry.endsWith("/layout")) continue;
        for (const f of list) if (typeof f === "string" && f.endsWith(".js")) files.add(f.replace(/^\/_next\//, ""));
      }
      result.set(route, [...files].reduce((sum, f) => sum + size(f), 0));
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

const kb = (n) => `${(n / 1024).toFixed(1)} kB`;

function main() {
  const update = process.argv.includes("--update");
  const current = new Map();
  for (const app of APPS) for (const [route, bytes] of routeSizes(app)) current.set(`${app} ${route}`, bytes);
  // A scan that finds a handful of routes has lost the build layout (it happened once with Turbopack): do not pass silently.
  if (current.size < MIN_ROUTES) throw new Error(`найдено маршрутов: ${current.size} (< ${MIN_ROUTES}) — раскладка сборки изменилась, чините скрипт`);
  console.log(`Просмотрено маршрутов: ${current.size}`);

  if (update) {
    const lines = [...current].sort(([a], [b]) => a.localeCompare(b)).map(([k, v]) => `${k} ${v}`);
    fs.writeFileSync(
      BASELINE,
      ["# First Load JS (gzip, байт) по маршрутам: <приложение> <маршрут> <байт>. Рост > 3 % валит CI (scripts/check-bundle.mjs).", ...lines].join("\n") + "\n",
    );
    console.log(`bundle baseline записан: ${lines.length} маршрутов`);
    return;
  }

  const baseline = readBaseline();
  const grown = [];
  const shrunk = [];
  const fresh = [];
  console.log("Бюджет бандла: First Load JS (gzip) по маршрутам, допуск +3 %");
  for (const [key, bytes] of [...current].sort(([a], [b]) => a.localeCompare(b))) {
    const base = baseline.get(key);
    if (base === undefined) {
      fresh.push(key);
      console.log(`  ${key.padEnd(52)} ${kb(bytes).padStart(10)}  (нет в baseline)`);
      continue;
    }
    const delta = ((bytes - base) / base) * 100;
    console.log(`  ${key.padEnd(52)} ${kb(bytes).padStart(10)}  baseline ${kb(base).padStart(9)}  ${delta >= 0 ? "+" : ""}${delta.toFixed(1)} %`);
    if (bytes > base * (1 + TOLERANCE)) grown.push(`${key}: ${kb(base)} -> ${kb(bytes)} (+${delta.toFixed(1)} %)`);
    else if (bytes < base * (1 - TOLERANCE)) shrunk.push(`${key}: ${kb(base)} -> ${kb(bytes)}`);
  }
  for (const key of baseline.keys()) if (!current.has(key)) console.log(`  ${key}: маршрута больше нет — уберите из baseline (--update)`);
  if (fresh.length > 0) console.log(`\nНовые маршруты без бюджета (добавьте: node scripts/check-bundle.mjs --update): ${fresh.join(", ")}`);
  if (shrunk.length > 0) console.log(`\nБандл уменьшился — понизьте baseline (--update):\n  ${shrunk.join("\n  ")}`);
  if (grown.length > 0) {
    console.error(`\nБАНДЛ вырос больше чем на 3 %:\n  ${grown.join("\n  ")}`);
    process.exit(1);
  }
  console.log("\nБюджет бандла OK.");
}

try {
  main();
} catch (e) {
  console.error(e.message);
  process.exit(1);
}
