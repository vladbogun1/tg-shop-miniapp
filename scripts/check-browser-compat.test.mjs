import assert from "node:assert/strict";
import { test } from "node:test";
import { spawnSync } from "node:child_process";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { colorMixInJs, isGuarded, isMain } from "./check-browser-compat.mjs";

test("защита — проверка именно этого API; посторонний typeof рядом не прячет нарушение", () => {
  assert.equal(isGuarded("if(typeof window!=='undefined'){var a=x", ".toSorted("), false);
  assert.equal(isGuarded("var t=typeof Object.groupBy", "Object.groupBy"), true);
  assert.equal(isGuarded("typeof a.toSorted==='function'&&a", ".toSorted("), true);
  assert.equal(isGuarded("if('toSorted' in Array.prototype){a", ".toSorted("), true);
  assert.equal(isGuarded("a.withResolvers?.", "Promise.withResolvers"), true);
});

test("typeof другого API того же объекта тоже не защита (typeof Promise не оправдывает Promise.withResolvers)", () => {
  assert.equal(isGuarded("if(typeof Promise!=='undefined'){", "Promise.withResolvers"), false);
});

test("правило без имени API (синтаксис) защитой не прячется", () => {
  assert.equal(isGuarded("typeof window!=='undefined'&&typeof self", "static{"), false);
});

const block = "@supports not (color:color-mix(in srgb,red 50%,blue)){x}";

test("color-mix в JS: чанк с блоком-запасным вариантом освобождает только свои строки", () => {
  const css = "a{background:color-mix(in srgb,red 10%,blue)}".repeat(5);
  assert.deepEqual(colorMixInJs(`var c=\`${css}\`;var d=\`${block}\`;`), []);
});

test("color-mix в JS: то же в чанке без блока — нарушение", () => {
  assert.equal(colorMixInJs("a{background:color-mix(in srgb,red 10%,blue)}").length, 1);
});

test("color-mix в JS: один блок-запасной не освобождает целый чанк — далёкое использование ловится", () => {
  const far = "x".repeat(60_000);
  const hits = colorMixInJs(`var late=\`color-mix(in srgb,red,blue)\`;${far}var c=\`color-mix(in srgb,red 10%,blue)\`;var d=\`${block}\`;`);
  assert.equal(hits.length, 1);
});

test("запуск через junction/symlink не молчит: без аргументов — код 2 (а не тихий 0)", () => {
  const here = path.dirname(fileURLToPath(import.meta.url));
  const tmp = fs.mkdtempSync(path.join(os.tmpdir(), "compat-link-"));
  const link = path.join(tmp, "scripts-link");
  try {
    fs.symlinkSync(here, link, "junction");
  } catch {
    return; // links not allowed here: nothing to check
  }
  try {
    const r = spawnSync(process.execPath, [path.join(link, "check-browser-compat.mjs")], { encoding: "utf8" });
    assert.equal(r.status, 2, r.stderr);
    assert.ok(isMain(path.join(link, "check-browser-compat.mjs"), new URL("./check-browser-compat.mjs", import.meta.url).href));
  } finally {
    fs.rmSync(tmp, { recursive: true, force: true });
  }
});
