// @vitest-environment jsdom
import { beforeEach, describe, expect, it } from "vitest";
import { forgetLinkToken, takeLinkToken, tokenOf } from "./link-token";

const TOKEN = "k3Jd_9-aZ0qLmN7pRsTuVwXyZ1234567890abcdEFG";

describe("the token of a letter's link", () => {
  beforeEach(() => {
    window.sessionStorage.clear();
    window.history.replaceState(null, "", "/o/1");
  });

  it("leaves the address bar at once, the rest of the address stays", () => {
    window.history.replaceState(null, "", `/ru/o/1?chat=1#${TOKEN}`);
    expect(takeLinkToken("1")).toBe(TOKEN);
    expect(window.location.href).toMatch(/\/ru\/o\/1\?chat=1$/);
  });

  it("survives a reload, belongs to its order, and is forgotten once used", () => {
    window.history.replaceState(null, "", `/o/1#${TOKEN}`);
    takeLinkToken("1");
    expect(takeLinkToken("1")).toBe(TOKEN);
    expect(takeLinkToken("2")).toBeNull();
    forgetLinkToken("1");
    expect(takeLinkToken("1")).toBeNull();
  });

  it("an ordinary anchor is not a token", () => {
    expect(tokenOf("#chat")).toBeNull();
    expect(tokenOf("")).toBeNull();
    window.history.replaceState(null, "", "/o/1#chat");
    expect(takeLinkToken("1")).toBeNull();
    expect(window.location.hash).toBe("#chat");
  });
});
