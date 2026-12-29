import { describe, expect, it } from "vitest";
import { conflicted, done, enqueue, lost, next, outdated, refused, resolve, shown, storable, stuck, type EditQueue } from "./edit-queue";

const title = (before: string, after: string) => ({ field: "TITLE" as const, target: "", before, after });
const qty = (before: string, after: string) => ({ field: "QTY" as const, target: "7", before, after });
let n = 0;
const head = (version: number) => () => ({ key: `k${++n}`, version });

function send(queue: EditQueue, version = 1) {
  const step = next(queue, head(version));
  if (!step) throw new Error("нечего отправлять");
  return step;
}

describe("очередь правок", () => {
  it("неотправленные правки поля сливаются и сохраняют исходное «было»", () => {
    const q = enqueue(enqueue(enqueue([], title("А", "Б")), qty("1", "2")), title("Б", "В"));
    expect(q.map((e) => [e.field, e.before, e.after])).toEqual([["TITLE", "А", "В"], ["QTY", "1", "2"]]);
  });

  it("вернули как было — правки нет", () => {
    expect(enqueue(enqueue([], title("А", "Б")), title("Б", "А"))).toEqual([]);
  });

  it("одна команда за раз, следующая — от новой версии", () => {
    const first = send(enqueue(enqueue([], title("А", "Б")), qty("1", "2")), 5);
    expect(next(first.queue, head(5))).toBeNull();
    const second = send(done(first.queue, first.edit.id), 6);
    expect(second.edit).toMatchObject({ field: "QTY", head: { version: 6 } });
  });

  it("после обрыва связи уходит та же команда, а новая правка поля ждёт следом", () => {
    const first = send(enqueue([], title("А", "Б")), 5);
    const q = enqueue(lost(first.queue, first.edit.id), title("Б", "В"));
    const again = send(q, 9);
    expect(again.edit).toMatchObject({ after: "Б", head: first.edit.head });
    expect(send(done(again.queue, again.edit.id), 9).edit).toMatchObject({ before: "Б", after: "В", head: { version: 9 } });
  });

  it("устаревшая версия — новый ключ; после нескольких раз подряд решает человек", () => {
    let q = enqueue([], title("А", "Б"));
    const keys = new Set<string>();
    for (let i = 0; i < 4; i++) {
      const s = send(q, i);
      keys.add(s.edit.head.key);
      q = outdated(s.queue, s.edit.id);
    }
    expect(keys.size).toBe(4);
    expect(stuck(q)).toHaveLength(1);
  });

  it("поле уже изменили: спор, «моё» идёт поверх текущего, «сейчас» — забывает правку", () => {
    const s = send(enqueue([], qty("1", "2")));
    const q = conflicted(s.queue, s.edit.id, "5");
    expect(next(q, head(2))).toBeNull();
    expect(send(resolve(q, s.edit.id, true), 2).edit).toMatchObject({ before: "5", after: "2" });
    expect(resolve(q, s.edit.id, false)).toEqual([]);
  });

  it("отказ при более поздней правке того же поля: спорит уже она, со старым «было»", () => {
    const s = send(enqueue([], qty("1", "0")));
    const q = refused(enqueue(s.queue, qty("0", "3")), s.edit.id, "Нельзя");
    expect(q).toMatchObject([{ before: "1", after: "3", state: "queued", head: null }]);
  });

  it("отказ и более поздняя правка вернула как было — правок не осталось", () => {
    const s = send(enqueue([], qty("1", "0")));
    expect(refused(enqueue(s.queue, qty("0", "1")), s.edit.id, "Нельзя")).toEqual([]);
  });

  it("новая правка заменяет отказанную и сравнивается с сервером", () => {
    const s = send(enqueue([], qty("1", "0")));
    const q = enqueue(refused(s.queue, s.edit.id, "Нельзя"), qty("0", "4"));
    expect(q).toMatchObject([{ before: "1", after: "4", state: "queued" }]);
  });

  it("показывает последнюю правку поверх ответа сервера", () => {
    const s = send(enqueue([], qty("1", "2")));
    const q = enqueue(s.queue, qty("2", "3"));
    expect(shown(q, "QTY", "7", "1")).toBe("3");
    expect(shown(q, "QTY", "8", "1")).toBe("1");
  });

  it("на устройстве не остаётся денег", () => {
    const q = enqueue(enqueue([], qty("1", "2")), { field: "UNIT", target: "7", before: "1.00", after: "2.00" });
    expect(storable(q).map((e) => e.field)).toEqual(["QTY"]);
  });
});
