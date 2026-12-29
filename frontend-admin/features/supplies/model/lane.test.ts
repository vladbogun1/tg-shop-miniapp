import { ApiError } from "@shop/core/errors";
import { describe, expect, it, vi } from "vitest";
import { PendingEditsError, saveState, SupplyLane } from "./lane";
import type { PendingEdit } from "./edit-queue";
import type { SupplyMutation } from "./types";

const ok = (version: number): SupplyMutation => ({ id: "1", version, changed: true, nextAction: "LOOK", warnings: [] }) as unknown as SupplyMutation;
const refuse = (code: string, details = {}, status = 409) => new ApiError("Отказ", status, code, undefined, details);
const offline = () => new ApiError("нет связи", 0);

function stand(stored: PendingEdit[] = []) {
  let key = 0;
  const sent: { field: string; before: string; after: string; key: string; version: number }[] = [];
  const answers: (SupplyMutation | Error)[] = [];
  const timers: (() => void)[] = [];
  const saved: PendingEdit[][] = [];
  const changed = vi.fn();
  const lane = new SupplyLane({
    sendEdit: async (e, head) => {
      sent.push({ field: e.field, before: e.before, after: e.after, ...head });
      const a = answers.shift() ?? ok(head.version + 1);
      if (a instanceof Error) throw a;
      return a;
    },
    newKey: () => `k${++key}`,
    changed,
    load: () => stored,
    save: (q) => saved.push(q),
    later: (_ms, run) => timers.push(run),
  });
  const quiet = async () => {
    for (let i = 0; i < 40; i++) await Promise.resolve();
  };
  return { lane, sent, answers, timers, saved, changed, quiet };
}

describe("полоса команд поставки", () => {
  it("правки идут по одной, каждая от версии предыдущей", async () => {
    const s = stand();
    s.lane.saw(5);
    s.lane.edit("QTY", "1", "2", "1");
    s.lane.edit("QTY", "2", "7", "3");
    await s.quiet();
    expect(s.sent.map((x) => [x.after, x.version])).toEqual([["2", 5], ["7", 6]]);
    expect(saveState(s.lane.snapshot())).toBe("saved");
  });

  it("сохранённое видно, пока не дошла поставка новой версии", async () => {
    const s = stand();
    s.lane.saw(5);
    s.lane.edit("QTY", "1", "2", "1");
    await s.quiet();
    expect(s.lane.value("QTY", "1", "1")).toBe("2");
    s.lane.saw(5);
    expect(s.lane.value("QTY", "1", "1")).toBe("2");
    s.lane.saw(6);
    expect(s.lane.value("QTY", "1", "9")).toBe("9");
  });

  it("связь пропала: повтор тем же ключом, действие не начинается", async () => {
    const s = stand();
    s.answers.push(offline(), offline());
    s.lane.saw(5);
    s.lane.edit("QTY", "1", "2", "1");
    await s.quiet();
    expect(saveState(s.lane.snapshot())).toBe("offline");
    const send = vi.fn();
    await expect(s.lane.run("FIX", null, send)).rejects.toBeInstanceOf(PendingEditsError);
    expect(send).not.toHaveBeenCalled();
    expect(s.timers).toHaveLength(1);
    s.timers.shift()?.();
    await s.quiet();
    expect(new Set(s.sent.map((x) => x.key)).size).toBe(1);
    expect(saveState(s.lane.snapshot())).toBe("saved");
  });

  it("поставку изменили в другом поле — правка сама уходит от новой версии", async () => {
    const s = stand();
    s.answers.push(refuse("VERSION_CONFLICT", { currentVersion: 9 }));
    s.lane.saw(5);
    s.lane.edit("QTY", "1", "2", "1");
    await s.quiet();
    expect(s.sent.map((x) => x.version)).toEqual([5, 9]);
    expect(s.sent[0].key).not.toBe(s.sent[1].key);
  });

  it("то же поле изменил другой: спор держит действие, «моё» уходит поверх", async () => {
    const s = stand();
    s.answers.push(refuse("VALUE_CHANGED", { current: "4" }));
    s.lane.saw(5);
    s.lane.edit("QTY", "1", "2", "1");
    await s.quiet();
    const spor = s.lane.snapshot().queue[0];
    expect(spor).toMatchObject({ state: "conflict", current: "4", after: "2" });
    await expect(s.lane.run("FIX", null, vi.fn())).rejects.toBeInstanceOf(PendingEditsError);
    s.lane.settle(spor.id, true);
    await s.quiet();
    expect(s.sent[1]).toMatchObject({ before: "4", after: "2" });
  });

  it("ту же правку уже отправила вторая вкладка — спорить не о чем", async () => {
    const s = stand();
    s.answers.push(refuse("VALUE_CHANGED", { current: "2" }));
    s.lane.saw(5);
    s.lane.edit("QTY", "1", "2", "1");
    await s.quiet();
    expect(saveState(s.lane.snapshot())).toBe("saved");
  });

  it("действие ждёт правки и берёт их версию", async () => {
    const s = stand();
    s.lane.saw(5);
    s.lane.edit("QTY", "1", "2", "1");
    const heads: number[] = [];
    await s.lane.run("FIX", {}, async (h) => {
      heads.push(h.version);
      return ok(7);
    });
    expect(heads).toEqual([6]);
  });

  it("действие без ответа повторяется тем же ключом, другое действие — новым", async () => {
    const s = stand();
    s.lane.saw(5);
    const keys: string[] = [];
    const send = async (h: { key: string }) => {
      keys.push(h.key);
      if (keys.length === 1) throw offline();
      return ok(6);
    };
    await expect(s.lane.run("ANSWER", { a: 1 }, send)).rejects.toBeInstanceOf(ApiError);
    await s.lane.run("ANSWER", { a: 2 }, send);
    await s.lane.run("ANSWER", { a: 1 }, send);
    expect(keys[0]).toBe(keys[2]);
    expect(keys[1]).not.toBe(keys[0]);
  });

  it("повтор после обрыва — с прежним телом, даже если расчёт на экране уже другой", async () => {
    const s = stand();
    s.lane.saw(5);
    const bodies: string[] = [];
    let lostOnce = false;
    const post = (token: string) => async () => {
      bodies.push(token);
      if (!lostOnce) {
        lostOnce = true;
        throw offline();
      }
      return ok(6);
    };
    await expect(s.lane.run("POST", "box", post("t1"))).rejects.toBeInstanceOf(ApiError);
    await s.lane.run("POST", "box", post("t2"));
    await s.lane.run("POST", "box", post("t3"));
    expect(bodies).toEqual(["t1", "t1", "t3"]);
  });

  it("число пересчёта держится, пока не пришла ведомость с ним", async () => {
    const s = stand();
    s.lane.saw(5);
    s.lane.edit("COUNT", "1|a", "3;;0;;", "");
    await s.quiet();
    s.lane.saw(6);
    expect(s.lane.value("COUNT", "1|a", "")).toBe("3;;0;;");
    s.lane.saw(6, "sheet");
    expect(s.lane.value("COUNT", "1|a", "4;;0;;")).toBe("4;;0;;");
  });

  it("расчёт ждёт введённое и не идёт без связи", async () => {
    const s = stand();
    s.lane.saw(5);
    s.lane.edit("COUNT", "1|a", "3;;0;;", "");
    await s.lane.flush();
    expect(s.sent).toHaveLength(1);
    s.answers.push(offline(), offline());
    s.lane.edit("COUNT", "1|a", "4;;0;;", "3;;0;;");
    await expect(s.lane.flush()).rejects.toBeInstanceOf(PendingEditsError);
  });

  it("устаревшая версия: повторяется только то, что можно", async () => {
    const s = stand();
    s.lane.saw(5);
    const versions: number[] = [];
    const send = async (h: { version: number }) => {
      versions.push(h.version);
      if (h.version < 8) throw refuse("VERSION_CONFLICT", { currentVersion: 8 });
      return ok(9);
    };
    await expect(s.lane.run("FIX", null, send)).rejects.toMatchObject({ code: "VERSION_CONFLICT" });
    expect(versions).toEqual([5]);
    versions.length = 0;
    s.lane.saw(8);
    await s.lane.run("ANSWER", null, send, true);
    expect(versions).toEqual([8]);
  });

  it("правки, пережившие закрытие вкладки, ждут поставку и уходят", async () => {
    const kept: PendingEdit = { id: 1, field: "QTY", target: "1", before: "1", after: "2", state: "queued", head: null, stale: 0, current: null, message: null };
    const s = stand([kept]);
    s.lane.kick();
    await s.quiet();
    expect(s.sent).toEqual([]);
    s.lane.saw(3);
    await s.quiet();
    expect(s.sent).toMatchObject([{ after: "2", version: 3 }]);
    expect(s.saved.at(-1)).toEqual([]);
  });
});
