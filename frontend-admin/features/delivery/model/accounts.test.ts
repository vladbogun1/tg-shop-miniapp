import { describe, expect, it } from "vitest";
import { accountActions, accountJob, keyNeededText, keyText, parcelsText, selectQuestion } from "./accounts";
import type { NpAccount } from "./types";

const base: NpAccount = { id: "1", name: "Первый", keyState: "SET", keyTail: "1111", serverKey: false, creating: false, closed: false, inWork: 0, moving: 0, deletable: false, sender: null, notReady: null };

describe("кабинеты НП", () => {
  it("склоняет посылки", () => {
    expect([1, 3, 5, 11, 21, 112].map(parcelsText)).toEqual(["1 посылка", "3 посылки", "5 посылок", "11 посылок", "21 посылка", "112 посылок"]);
  });
  it("говорит, чем занят кабинет", () => {
    expect(accountJob({ ...base, creating: true, moving: 2 })).toBe("В работе 2 посылки");
    expect(accountJob({ ...base, closed: true, moving: 5, notReady: "он закрыт" })).toBe("Закрыт, доводит до конца старые: 5 посылок");
    expect(accountJob({ ...base, notReady: "не выбраны отделения отправки" })).toContain("не выбраны отделения");
  });
  it("ключ показывает только хвостом", () => {
    expect(keyText(base)).toBe("Ключ ···· 1111");
    expect(keyText({ ...base, keyState: "BROKEN" })).toContain("заново");
  });
  it("создающий кабинет не закрыть, не стереть и не удалить", () => {
    expect(accountActions({ ...base, creating: true }, true)).toEqual(["check", "load", "rename", "key"]);
  });
  it("ключ не стереть, пока есть посылки; удалить можно только пустой", () => {
    expect(accountActions({ ...base, closed: true, inWork: 1 }, true)).not.toContain("eraseKey");
    expect(accountActions({ ...base, closed: true }, true)).toContain("eraseKey");
    expect(accountActions({ ...base, deletable: true }, true)).toContain("remove");
  });
  it("недавно полученные держат ключ, но не выдаются за посылки в пути", () => {
    const received = { ...base, closed: true, inWork: 7 };
    expect(accountJob(received)).toBe("Закрыт, посылок в работе нет");
    expect(keyNeededText(received)).toContain("7 посылок получены");
    expect(keyNeededText({ ...received, moving: 1 })).toBeNull();
  });
  it("обычный админ ключи и выбор не меняет", () => {
    expect(accountActions(base, false)).toEqual(["check", "load"]);
  });
  it("перед переключением называет, что останется у прежнего", () => {
    const text = selectQuestion({ ...base, name: "Второй" }, { ...base, creating: true, inWork: 334, moving: 43 }).lines.join(" ");
    expect(text).toContain("Уже оформленные заказы и посылки останутся за «Первый»");
  });
});
