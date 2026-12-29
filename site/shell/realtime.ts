"use client";

/**
 * New messages of the open order chat. A signed-in customer gets them over the socket (it authenticates with the
 * `access` cookie). A guest has no session, so while the tab is visible the latest page is asked every few seconds.
 */
import { useEffect, useState } from "react";
import { POLL_INTERVAL } from "@shop/core/query";
import type { Message } from "@shop/core/types";
import { refreshSession } from "@/lib/api";
import { useOrderAccess } from "@/lib/order-access";
import { connectOrderChat } from "@/lib/ws";

/** `ready`: the history is loaded. `append` ignores a message it has already seen. Returns "connected". */
export function useOrderRealtime(orderId: string, ready: boolean, append: (m: Message) => void): boolean {
  const { api, guest } = useOrderAccess();
  const [connected, setConnected] = useState(false);

  // Starts after the history loaded (that request also refreshed the session cookie if it had expired, so the
  // handshake carries a valid one). A dropped socket refreshes the session before STOMP's own reconnect, because
  // the 15-minute access cookie may be what it died of.
  useEffect(() => {
    if (!ready || guest) return;
    let wasUp = false;
    const conn = connectOrderChat(orderId, append, (up) => {
      setConnected(up);
      if (up) wasUp = true;
      else if (wasUp) {
        wasUp = false;
        void refreshSession();
      }
    });
    return () => conn.disconnect();
  }, [orderId, ready, guest, append]);

  useEffect(() => {
    if (!ready || !guest) return;
    let stopped = false;
    let asking = false;
    const ask = async () => {
      if (asking || document.visibilityState !== "visible") return;
      asking = true;
      try {
        const latest = await api.messages(orderId);
        if (stopped) return;
        latest.forEach(append);
        setConnected(true);
      } catch {
        if (!stopped) setConnected(false);
      } finally {
        asking = false;
      }
    };
    void ask();
    const timer = window.setInterval(() => void ask(), POLL_INTERVAL.chat);
    const onVisible = () => void ask();
    document.addEventListener("visibilitychange", onVisible);
    return () => {
      stopped = true;
      window.clearInterval(timer);
      document.removeEventListener("visibilitychange", onVisible);
    };
  }, [orderId, ready, guest, append, api]);

  return connected;
}
