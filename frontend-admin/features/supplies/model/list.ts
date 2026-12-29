/** Список поставок: что сказать о каждой одной строкой и как разложить их по секциям. */
import { formatDayMonth, momentParts } from "@shop/core/time";
import { questions, units } from "./format";
import type { SupplyCard, SupplyPage } from "./types";

export type Tone = "neutral" | "ok" | "warn" | "danger" | "info";
export interface CardState {
  text: string;
  note: string;
  tone: Tone;
}

const TRANSPORT: Record<SupplyCard["transport"], string> = { ORDERED: "Заказано", IN_TRANSIT: "В пути", CUSTOMS: "На таможне" };

/** Одно состояние на строку: сначала то, чего поставка ждёт от человека, потом её этап. */
export function stateOf(c: SupplyCard): CardState {
  if (c.deleted) return { text: "Удалена", note: "Можно восстановить", tone: "neutral" };
  return waitingState(c) ?? phaseState(c);
}

function waitingState(c: SupplyCard): CardState | null {
  const ask = c.asks;
  if (!ask) return null;
  switch (ask.kind) {
    case "UNFINISHED_COUNT":
      return { text: "Пересчёт не закончен", note: "Продолжите с того же места", tone: "warn" };
    case "PUT_ASIDE":
      return { text: "Есть расхождение", note: `Отложено ${units(ask.count)}`, tone: "warn" };
    case "LATE":
      return { text: "Опаздывает", note: arrival(c) ?? "Срок доставки прошёл", tone: "danger" };
    case "FREIGHT_BILL":
      return { text: "Нужен счёт за доставку", note: "Внесите сумму доставки", tone: "warn" };
    case "CHECK":
      return checkState(c);
  }
}

function checkState(c: SupplyCard): CardState {
  if (c.questions > 0) return { text: questions(c.questions), note: "Сверить с магазином", tone: "warn" };
  if (c.nextAction === "FIX") return { text: "Сверка готова", note: "Можно зафиксировать", tone: "ok" };
  return { text: "Нужна сверка", note: "Проверьте отмеченные строки", tone: "warn" };
}

function phaseState(c: SupplyCard): CardState {
  switch (c.phase) {
    case "READING":
      return { text: "Читаем документы", note: "Можно не ждать здесь", tone: "info" };
    case "REVIEW":
      return checkState(c);
    case "FIXED":
      return { text: TRANSPORT[c.transport], note: arrival(c) ?? "Срок не указан", tone: "info" };
    case "PARTIAL":
      return { text: "Приехало не всё", note: `Зачислено ${c.sums.received} из ${c.sums.units}`, tone: "info" };
    case "RECEIVED":
      return { text: c.costs?.closed ? "Завершена" : "Получена", note: receivedNote(c), tone: "ok" };
    case "CANCELLED":
      return { text: "Отменена", note: "", tone: "neutral" };
    case "MERGED":
      return { text: "Объединена", note: "Товары в другой поставке", tone: "neutral" };
  }
}

function receivedNote(c: SupplyCard): string {
  if (c.costs?.closed) return "Все расходы учтены";
  if (c.costs?.freight === "WAITING") return c.costs.due ? `Счёт за доставку до ${formatDayMonth(c.costs.due)}` : "Ждём счёт за доставку";
  return `Зачислено ${units(c.sums.received)}`;
}

function arrival(c: SupplyCard): string | null {
  const day = c.shipment?.to ?? c.shipment?.from;
  return day ? `Ждём к ${formatDayMonth(day)}` : null;
}

export interface Section {
  key: string;
  title: string;
  items: SupplyCard[];
}

/** Ждущие — отдельно и сверху; остальное по месяцам создания. Строка с делом второй раз ниже не повторяется. */
export function sections(pages: readonly SupplyPage[]): Section[] {
  const waiting = pages[0]?.waiting ?? [];
  const above = new Set(waiting.map((c) => c.id));
  const out: Section[] = waiting.length > 0 ? [{ key: "waiting", title: "Нужно ваше действие", items: [...waiting] }] : [];
  const seen = new Set<string>(above);
  for (const c of pages.flatMap((p) => p.items)) {
    // Пока список открыт, поставка могла перейти на соседнюю страницу и прийти дважды.
    if (seen.has(c.id)) continue;
    seen.add(c.id);
    const title = monthOf(c.createdAt);
    const last = out[out.length - 1];
    if (last && last.title === title) last.items.push(c);
    else out.push({ key: `${title}-${c.id}`, title, items: [c] });
  }
  return out;
}

function monthOf(iso: string): string {
  const { month = "", year = "" } = momentParts(new Date(iso), { month: "long", year: "numeric" }, "ru");
  return `${month.charAt(0).toUpperCase()}${month.slice(1)} ${year}`;
}
