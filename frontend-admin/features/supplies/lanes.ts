"use client";

/**
 * Полосы команд открытых поставок: одна на поставку, живёт дольше экрана, чтобы правка, сделанная перед уходом,
 * всё-таки ушла. Здесь `model/lane.ts` соединяется с API, хранилищем и кэшем запросов.
 */
import { useQueryClient, type QueryClient } from "@tanstack/react-query";
import { ApiError } from "@shop/core/errors";
import { newIdempotencyKey } from "@shop/core/http";
import { createStorage } from "@shop/core/storage";
import { useEffect, useState, useSyncExternalStore } from "react";
import { onUnauthorized, sessionSubject } from "@/lib/session";
import { suppliesApi } from "./api";
import { supplyKeys } from "./keys";
import { countCommand, countPlace } from "./model/count";
import type { PendingEdit } from "./model/edit-queue";
import { SupplyLane, type LaneState } from "./model/lane";

const kept = createStorage("local", "supply-edits:");
const lanes = new Map<string, SupplyLane>();

/** Серверу нужен UUID; без `crypto.randomUUID` общий генератор отдаёт те же 16 байт без дефисов. */
export function commandKey(): string {
  const key = newIdempotencyKey();
  return key.includes("-") ? key : key.replace(/^(.{8})(.{4}).(.{3}).(.{3})(.{12})$/, "$1-$2-4$3-8$4-$5");
}

function laneOf(id: string, client: QueryClient): SupplyLane {
  const who = sessionSubject();
  const place = `${who ?? "?"}:${id}`;
  const known = lanes.get(place);
  if (known) return known;
  const lane = new SupplyLane({
    // Полоса могла пережить выход: под чужим входом её правки не уходят, а ждут своего админа.
    sendEdit: async (e, head) => {
      if (sessionSubject() !== who) throw new ApiError("Вошёл другой админ", 401);
      if (e.field === "COUNT") {
        const { box, goods } = countPlace(e.target);
        return suppliesApi.count(id, box, countCommand(goods, e.after, e.before), head);
      }
      return suppliesApi.edit(id, { field: e.field, targetId: e.target || null, value: e.after, expected: e.before }, head);
    },
    newKey: commandKey,
    changed: () => {
      void client.invalidateQueries({ queryKey: supplyKeys.one(id) });
      void client.invalidateQueries({ queryKey: supplyKeys.history(id) });
      void client.invalidateQueries({ queryKey: supplyKeys.lists() });
    },
    load: () => kept.getJson<PendingEdit[]>(place) ?? [],
    save: (queue) => {
      if (queue.length > 0) kept.setJson(place, queue);
      else kept.removeItem(place);
    },
    later: (ms, run) =>
      window.setTimeout(() => {
        if (lanes.get(place) === lane) run();
      }, ms),
  });
  lanes.set(place, lane);
  return lane;
}

// Вышли из админки: неотправленное остаётся на устройстве под своим админом, но под чужим входом не уйдёт.
onUnauthorized(() => lanes.clear());

/** Полоса поставки и её состояние. */
export function useLane(id: string): { lane: SupplyLane; state: LaneState } {
  const client = useQueryClient();
  const [lane] = useState(() => laneOf(id, client));
  const state = useSyncExternalStore(lane.subscribe, lane.snapshot, lane.snapshot);
  useEffect(() => {
    window.addEventListener("online", lane.kick);
    return () => window.removeEventListener("online", lane.kick);
  }, [lane]);
  return { lane, state };
}
