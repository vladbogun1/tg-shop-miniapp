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

test("routeSizes считает все клиентские чанки маршрута, включая error / not-found / global-error", async () => {
  const fs = await import("node:fs");
  const os = await import("node:os");
  const path = await import("node:path");
  const zlib = await import("node:zlib");
  const { routeSizes } = await import("./check-bundle.mjs");
  const root = fs.mkdtempSync(path.join(os.tmpdir(), "bundle-"));
  try {
    const next = path.join(root, "site", ".next");
    const chunk = (name, text) => {
      fs.mkdirSync(path.join(next, "static/chunks"), { recursive: true });
      fs.writeFileSync(path.join(next, "static/chunks", name), text);
      return zlib.gzipSync(text, { level: 9 }).length;
    };
    const sizes = {
      main: chunk("main.js", "m".repeat(5000) + Math.random()),
      layout: chunk("layout.js", "l".repeat(4000) + Math.random()),
      page: chunk("page.js", "p".repeat(3000) + Math.random()),
      error: chunk("error.js", "e".repeat(2000) + Math.random()),
      globalError: chunk("global-error.js", "g".repeat(1000) + Math.random()),
    };
    fs.writeFileSync(path.join(next, "build-manifest.json"), JSON.stringify({ rootMainFiles: ["static/chunks/main.js"] }));
    const dir = path.join(next, "server/app/cart");
    fs.mkdirSync(dir, { recursive: true });
    const entry = (n) => ["/_next/static/chunks/" + n];
    const manifest = {
      entryJSFiles: {
        "[project]/site/app/layout": entry("layout.js"),
        "[project]/site/app/error": entry("error.js"),
        "[project]/site/app/global-error": entry("global-error.js"),
        "[project]/site/app/cart/page": entry("page.js"),
      },
    };
    fs.writeFileSync(path.join(dir, "page_client-reference-manifest.js"), `globalThis.__RSC_MANIFEST = { "/cart/page": ${JSON.stringify(manifest)} };`);
    const result = routeSizes("site", root);
    const cart = result.get("/cart");
    assert.ok(cart, "маршрут найден");
    assert.equal(cart.ownChunk, true);
    assert.equal(cart.bytes, sizes.main + sizes.layout + sizes.page + sizes.error + sizes.globalError);
  } finally {
    fs.rmSync(root, { recursive: true, force: true });
  }
});
