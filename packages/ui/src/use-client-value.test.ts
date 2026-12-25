// @vitest-environment jsdom
import { renderToString } from "react-dom/server";
import { createElement } from "react";
import { describe, expect, it } from "vitest";
import { renderHook } from "./test-hook";
import { useClientValue } from "./use-client-value";

describe("useClientValue", () => {
  it("в браузере отдаёт read(), на сервере — serverValue", () => {
    const h = renderHook(() => useClientValue(() => "client", "server"));
    expect(h.result.current).toBe("client");
    function Probe() {
      return createElement("span", null, useClientValue(() => "client", "server"));
    }
    expect(renderToString(createElement(Probe))).toContain("server");
  });
});
