import { describe, expect, it } from "vitest";
import type { RelayStatus } from "../api";
import { spareWay } from "./relays";

const status = (relay: RelayStatus["relay"], broken = false) => ({ relay, broken }) as RelayStatus;

describe("spareWay", () => {
  it("после Resend идёт подключённый Brevo", () => {
    expect(spareWay("RESEND", [status("RESEND"), status("BREVO")])).toBe("через Brevo");
  });
  it("без рабочего Brevo — почта магазина", () => {
    expect(spareWay("RESEND", [status("RESEND")])).toBe("с почты магазина");
    expect(spareWay("RESEND", [status("BREVO", true)])).toBe("с почты магазина");
  });
  it("после Brevo всегда почта магазина", () => {
    expect(spareWay("BREVO", [status("RESEND"), status("BREVO")])).toBe("с почты магазина");
  });
});
