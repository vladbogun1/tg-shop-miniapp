/**
 * Guard against a React regression: the react-dom that Next bundles must hydrate a host element whose content arrives
 * while React is rendering that element. Next 15.5 did not (#418, args=HTML); Next 16 does, and the site relied on a
 * webpack loader until then. If this fails after a Next upgrade, the bundled React lost the fix again.
 * It runs the bundled React on a bare page, where the timing is fixed (on the real site it is milliseconds).
 */
import { readFileSync } from "node:fs";
import { createRequire } from "node:module";
import type { Page } from "@playwright/test";
import { expect, test } from "./fixtures.js";

const require = createRequire(import.meta.url);
const read = (pkg: string, file: string) =>
  readFileSync(require.resolve(`next/dist/compiled/${pkg}/cjs/${file}.production.js`), "utf8");

/** Hydrates <main> whose child arrives in the microtask after React first asks for it. */
async function hydrationErrors(page: Page, reactDomClient: string): Promise<string[]> {
  await page.setContent("<div id=root><main><p>text</p></main></div>");
  return page.evaluate(
    async (sources) => {
      const loaded: Record<string, any> = {};
      const load = (name: string): any => {
        if (!loaded[name]) {
          const module = { exports: {} };
          new Function("module", "exports", "require", "process", sources[name])(module, module.exports, load, { env: {} });
          loaded[name] = module.exports;
        }
        return loaded[name];
      };
      const React = load("next/dist/compiled/react");
      const chunk: any = Promise.resolve();
      const child = {
        $$typeof: Symbol.for("react.lazy"),
        _payload: chunk,
        _init() {
          if (chunk.status === "fulfilled") return chunk.value;
          chunk.then(() => Object.assign(chunk, { status: "fulfilled", value: React.createElement("p", null, "text") }));
          throw chunk;
        },
      };
      const errors: string[] = [];
      React.startTransition(() =>
        load("client").hydrateRoot(document.getElementById("root"), React.createElement("main", null, child), {
          onRecoverableError: (e: Error) => errors.push(e.message),
        }),
      );
      await new Promise((r) => setTimeout(r, 300));
      const main = document.querySelector("main")!;
      if (main.innerHTML !== "<p>text</p>" || !Object.keys(main).some((k) => k.startsWith("__reactFiber"))) errors.push("not hydrated");
      return errors;
    },
    {
      client: reactDomClient,
      "next/dist/compiled/react": read("react", "react"),
      "next/dist/compiled/react-dom": read("react-dom", "react-dom"),
      "next/dist/compiled/scheduler": read("scheduler", "scheduler"),
    } as Record<string, string>,
  );
}

test("React із Next гідрує вміст, що приходить під час рендеру", async ({ page }) => {
  expect(await hydrationErrors(page, read("react-dom", "react-dom-client"))).toEqual([]);
});
