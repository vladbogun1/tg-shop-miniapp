import assert from "node:assert/strict";
import { test } from "node:test";
import { judge } from "./check-bundle.mjs";

const page = (bytes, ownChunk = true) => ({ bytes, ownChunk });
const baseline = new Map([
  ["site /[locale]/cart", 1000],
  ["site /[locale]/catalog", 2000],
]);

test("в пределах допуска — чисто", () => {
  const v = judge(new Map([["site /[locale]/cart", page(1020)], ["site /[locale]/catalog", page(2000)]]), baseline);
  assert.deepEqual([v.grown, v.missing, v.noChunk], [[], [], []]);
});

test("рост больше 3 % — grown", () => {
  const v = judge(new Map([["site /[locale]/cart", page(1100)], ["site /[locale]/catalog", page(2000)]]), baseline);
  assert.deepEqual(v.grown, ["site /[locale]/cart"]);
});

test("маршрут из baseline пропал — missing, а не «бандл уменьшился»", () => {
  const v = judge(new Map([["site /[locale]/cart", page(1000)]]), baseline);
  assert.deepEqual(v.missing, ["site /[locale]/catalog"]);
});

test("страница без собственного чанка — noChunk; страницы из списка исключений можно", () => {
  const v = judge(
    new Map([["site /[locale]/cart", page(500, false)], ["site /[locale]/catalog", page(2000)], ["site /_not-found", page(300, false)]]),
    baseline,
  );
  assert.deepEqual(v.noChunk, ["site /[locale]/cart"]);
  assert.deepEqual(v.shrunk, ["site /[locale]/cart"]);
});
