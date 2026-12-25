"use client";

/**
 * NotificationsBell — ChiSetup envelope button for the headers.
 * Polls GET /api/me/unread-count (~20s). HIDDEN entirely when nothing is unread;
 * when there are unread messages it shows the envelope + count badge and opens
 * the NotificationsModal (conversations inbox) on tap. Query key + polling and
 * the exact zero-count hide behavior are preserved from the original.
 */
import { useQuery } from "@tanstack/react-query";
import { meKeys } from "@shop/customer/account/keys";
import { POLL_INTERVAL } from "@shop/core/query";
import { AnimatePresence, motion } from "framer-motion";
import { Mail } from "lucide-react";
import dynamic from "next/dynamic";
import { useState } from "react";
import { useT } from "@/i18n/context";
import { customerApi } from "@/lib/api";
import { useAccessToken } from "@/lib/auth";
import { haptic } from "@/platform/telegram";
import { withChunkStub } from "@shop/ui/chunk-stub";

/** Окно нужно только тем, у кого есть непрочитанное, — в стартовый бандл не входит. */
const NotificationsModal = dynamic(() => withChunkStub(import("./NotificationsModal").then((m) => m.NotificationsModal)));

export function NotificationsBell() {
  const t = useT();
  const [open, setOpen] = useState(false);
  const token = useAccessToken();
  const { data } = useQuery({
    queryKey: meKeys.unreadCount,
    queryFn: () => customerApi.unreadCount(),
    // Polling before the sign-in finished produced a 403 every 20s and an empty bell.
    enabled: !!token,
    refetchInterval: POLL_INTERVAL.badge,
    refetchOnWindowFocus: true,
    retry: false,
  });

  const count = data?.count ?? 0;
  // Появилось непрочитанное — окно грузится заранее и остаётся: счётчик обнуляется, пока его читают.
  const [needed, setNeeded] = useState(false);
  if (count > 0 && !needed) setNeeded(true);

  return (
    <>
      <AnimatePresence>
        {count > 0 && (
          <motion.button
            type="button"
            initial={{ opacity: 0, scale: 0.6 }}
            animate={{ opacity: 1, scale: 1 }}
            exit={{ opacity: 0, scale: 0.6 }}
            whileTap={{ scale: 0.92 }}
            transition={{ type: "spring", stiffness: 500, damping: 28 }}
            onClick={() => {
              haptic();
              setOpen(true);
            }}
            aria-label={t("notifications.unread", { n: count })}
            title={t("notifications.unread", { n: count })}
            className="tap relative flex h-11 w-11 shrink-0 items-center justify-center rounded-[var(--r)] border border-[var(--line)] bg-[var(--surface-2)] text-[var(--ink)]"
          >
            <Mail className="h-5 w-5" strokeWidth={2.25} />
            <motion.span
              key={count}
              initial={{ scale: 0.5 }}
              animate={{ scale: 1 }}
              transition={{ type: "spring", stiffness: 600, damping: 24 }}
              className="font-display absolute -right-1.5 -top-1.5 flex h-[20px] min-w-[20px] items-center justify-center rounded-full bg-[var(--accent)] px-1 text-[10px] font-bold leading-none text-[var(--accent-ink)] shadow-[0_0_10px_rgba(255,102,0,.55)] ring-2 ring-[var(--bg)]"
              aria-hidden
            >
              {count > 99 ? "99+" : count}
            </motion.span>
          </motion.button>
        )}
      </AnimatePresence>
      {needed && <NotificationsModal open={open} onClose={() => setOpen(false)} />}
    </>
  );
}
