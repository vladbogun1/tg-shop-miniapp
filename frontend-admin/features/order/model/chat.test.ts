import { describe, expect, it } from "vitest";
import type { OrderMessage } from "../api";
import { appendMessage, mergeOlder, unreadFromCustomer } from "./chat";

const msg = (id: number, over: Partial<OrderMessage> = {}): OrderMessage =>
  ({ id, senderType: "CUSTOMER", readAt: null, createdAt: "2026-10-31T10:00:00Z", ...over }) as OrderMessage;

describe("appendMessage", () => {
  it("добавляет в хвост", () => {
    expect(appendMessage([msg(1)], msg(2)).map((m) => m.id)).toEqual([1, 2]);
  });
  it("повтор того же id не дублируется и возвращает тот же список", () => {
    const prev = [msg(1)];
    expect(appendMessage(prev, msg(1))).toBe(prev);
  });
  it("пустой кэш — один элемент", () => {
    expect(appendMessage(undefined, msg(5))).toHaveLength(1);
  });
});

describe("mergeOlder / unread", () => {
  it("старые страницы впереди и без дублей", () => {
    expect(mergeOlder([msg(3), msg(4)], [msg(1), msg(2), msg(3)]).map((m) => m.id)).toEqual([1, 2, 3, 4]);
    const latest = [msg(1)];
    expect(mergeOlder(latest, [])).toBe(latest);
  });
  it("непрочитанное — после моей отметки, прочитал ли коллега, неважно", () => {
    const chat = [msg(1, { readAt: "x" }), msg(2, { readAt: "x" }), msg(3, { readAt: "x" })];
    expect(unreadFromCustomer(chat, 1)).toBe(2);
    expect(unreadFromCustomer(chat, 3)).toBe(0);
  });
  it("ответ любого админа гасит всё, что было до него", () => {
    expect(unreadFromCustomer([msg(1), msg(2, { senderType: "ADMIN" }), msg(3)], 0)).toBe(1);
  });
  it("сообщения системы ответом не считаются", () => {
    expect(unreadFromCustomer([msg(1), msg(2, { senderType: "SYSTEM" })], 0)).toBe(1);
  });
  it("пока отметка или чат не загружены — 0", () => {
    expect(unreadFromCustomer([msg(1)], undefined)).toBe(0);
    expect(unreadFromCustomer(undefined, 0)).toBe(0);
  });
});
