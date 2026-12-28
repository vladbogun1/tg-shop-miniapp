"use client";

/**
 * Order chat embedded in the order page — the Mini App's chat (frontend/app/account/orders/[id]/
 * chat/page.tsx) as a panel: paged history, realtime via STOMP over /ws, mark-read, text + image
 * (picker or paste). Same endpoints; the WebSocket authenticates with the `access` cookie.
 */
import { useQuery } from "@tanstack/react-query";
import { AnimatePresence, m } from "framer-motion";
import { WifiOff, X } from "lucide-react";
import { useCallback, useEffect, useRef, useState } from "react";
import { hasUnreadFromShop } from "@shop/customer/chat/model";
import { useThread } from "@shop/customer/chat/use-thread";
import { orderKeys } from "@shop/customer/order/keys";
import { type Message, type OrderDetail, type SendMessageRequest } from "@shop/core/types";
import { noFadeFlash } from "@shop/ui/motion";
import { Button } from "@shop/ui/primitives";
import { useT } from "@/i18n/context";
import { api, refreshSession } from "@/lib/api";
import { useEscape } from "@/lib/hooks";
import { Image } from "@/lib/image";
import { useFmt } from "@/lib/use-fmt";
import { connectOrderChat } from "@/lib/ws";
import { ChatTopUpBanner } from "./ChatTopUpBanner";
import { Composer } from "./OrderComposer";
import { MessageBubble } from "./MessageBubble";
import { ReplyTo } from "./ReplyTo";

/** `order` — для плашки «Потрібна доплата» над перепиской. */
export function OrderChat({ orderId, order }: { orderId: string; order?: OrderDetail }) {
  const t = useT();
  const fmt = useFmt();
  const [connected, setConnected] = useState(false);
  const [lightbox, setLightbox] = useState<string | null>(null);
  const [replyTo, setReplyTo] = useState<Message | null>(null);
  const scrollRef = useRef<HTMLDivElement>(null);
  const closeLightbox = useCallback(() => setLightbox(null), []);
  useEscape(!!lightbox, closeLightbox);

  const { data, isLoading, isError, refetch } = useQuery({
    queryKey: orderKeys.messages(orderId),
    queryFn: () => api.messages(orderId),
  });

  const dayLabel = useCallback((iso: string) => fmt.dayLabel(iso), [fmt]);
  const { messages, appendMessage, hasMore, loadingEarlier, loadEarlier, byId, days } = useThread<Message>({
    history: data,
    fetchOlder: (before) => api.messages(orderId, before),
    scrollRef,
    dayLabel,
  });

  // Realtime. Starts after the history loaded (that request also refreshed the session cookie if
  // it had expired, so the handshake carries a valid one). A dropped socket refreshes the session
  // before STOMP's own reconnect, because the 15-minute access cookie may be what it died of.
  const historyReady = !!data;
  useEffect(() => {
    if (!historyReady) return;
    let wasUp = false;
    const conn = connectOrderChat(orderId, appendMessage, (up) => {
      setConnected(up);
      if (up) wasUp = true;
      else if (wasUp) {
        wasUp = false;
        void refreshSession();
      }
    });
    return () => conn.disconnect();
  }, [orderId, historyReady, appendMessage]);

  useEffect(() => {
    if (hasUnreadFromShop(messages)) {
      api.markRead(orderId).catch(() => {});
    }
  }, [orderId, messages]);

  async function handleSend(req: SendMessageRequest) {
    const sent = await api.sendMessage(orderId, { ...req, replyToMessageId: replyTo?.id });
    appendMessage(sent);
    setReplyTo(null);
  }

  return (
    <section id="chat" className="nb flex flex-col overflow-hidden" aria-labelledby="chat-title">
      <header className="flex items-center justify-between gap-3 border-b border-[var(--line)] bg-[var(--surface)] px-4 py-3">
        <h2 id="chat-title" className="text-[16px] font-display font-bold uppercase tracking-[.06em] text-[var(--ink)]">
          {t("order.chat")}
        </h2>
        <p className="flex items-center gap-1.5 text-[11px] font-display font-bold uppercase tracking-wide text-[var(--muted)]" aria-live="polite">
          <span
            className="inline-block h-2 w-2 rounded-full"
            style={{ background: connected ? "var(--ok)" : "var(--faint)" }}
          />
          {connected ? t("chat.online") : t("chat.connecting")}
        </p>
      </header>

      {order && <ChatTopUpBanner order={order} />}

      <div
        ref={scrollRef}
        className="h-[min(520px,60vh)] overflow-y-auto overscroll-contain bg-[#121214] px-3 py-3"
        role="log"
        aria-live="polite"
      >
        {isLoading && (
          <div className="flex flex-col gap-3">
            {[0, 1, 2].map((i) => (
              <div key={i} className={`shimmer h-12 ${i % 2 ? "ml-auto w-1/2" : "w-2/3"}`} />
            ))}
          </div>
        )}
        {isError && (
          <div className="mt-6 flex flex-col items-center gap-3 text-center">
            <WifiOff className="h-7 w-7 text-[var(--muted)]" strokeWidth={2.5} />
            <p className="text-[13px] font-semibold text-[var(--muted)]">{t("chat.error")}</p>
            <Button size="sm" variant="accent" onClick={() => void refetch()}>
              {t("common.retry")}
            </Button>
          </div>
        )}
        {!isLoading && !isError && messages.length === 0 && (
          <p className="mx-auto mt-10 max-w-xs text-center text-[13px] font-semibold text-[var(--muted)]">{t("chat.empty")}</p>
        )}
        <div className="flex flex-col gap-1.5">
          {hasMore && (
            <div className="mb-3 flex justify-center">
              <button
                type="button"
                onClick={() => void loadEarlier()}
                disabled={loadingEarlier}
                className="rounded-full border border-[var(--line)] bg-[var(--surface)] px-3 py-1.5 font-display text-[12px] font-semibold uppercase tracking-[.08em] text-[var(--muted)] hover:text-[var(--ink)] disabled:opacity-60"
              >
                {loadingEarlier ? t("common.loading") : t("chat.loadEarlier")}
              </button>
            </div>
          )}
          {days.map((day) => (
            <section key={`d-${day.key}`} className="flex flex-col gap-1.5" aria-label={day.label}>
              <div className="pointer-events-none sticky top-0 z-[2] my-2 flex justify-center">
                <span className="rounded-full border border-[var(--line)] bg-[var(--surface-2)] px-3 py-1 font-display text-[11px] font-semibold uppercase tracking-[.08em] text-[var(--muted)] shadow-[0_2px_8px_rgba(0,0,0,.35)]">
                  {day.label}
                </span>
              </div>
              {day.msgs.map((msg) => (
                <MessageBubble
                  key={msg.id}
                  msg={msg}
                  outgoing={msg.senderType === "CUSTOMER"}
                  repliedTo={msg.replyToMessageId ? byId.get(msg.replyToMessageId) ?? null : null}
                  onImageClick={setLightbox}
                  onReply={() => setReplyTo(msg)}
                />
              ))}
            </section>
          ))}
        </div>
      </div>

      <Composer onSend={handleSend} reply={<ReplyTo msg={replyTo} onCancel={() => setReplyTo(null)} />} />

      <AnimatePresence>
        {lightbox && (
          <m.div
            role="dialog"
            aria-modal="true"
            aria-label={t("chat.attachmentAlt")}
            {...noFadeFlash}
            initial={{ opacity: 0 }}
            animate={{ opacity: 1 }}
            exit={{ opacity: 0 }}
            onClick={closeLightbox}
            className="fixed inset-0 z-[80] flex items-center justify-center bg-[rgba(8,8,10,.94)] p-4 backdrop-blur-[6px]"
          >
            <button
              type="button"
              autoFocus
              aria-label={t("common.close")}
              onClick={closeLightbox}
              className="absolute right-4 top-4 grid h-12 w-12 place-items-center rounded-[var(--r)] border border-[var(--line)] bg-[var(--surface)] text-[var(--ink)]"
            >
              <X className="h-6 w-6" strokeWidth={2.5} />
            </button>
            <div onClick={(e) => e.stopPropagation()} className="max-w-[min(92vw,1100px)]">
              <Image src={lightbox} alt={t("chat.attachmentAlt")} size={1600} fit className="max-h-[86dvh] max-w-full rounded-[var(--r-card)] border border-[var(--line)]" />
            </div>
          </m.div>
        )}
      </AnimatePresence>
    </section>
  );
}
