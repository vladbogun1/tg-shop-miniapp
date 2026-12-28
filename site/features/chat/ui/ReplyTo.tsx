"use client";

/** Полоска «Ответ · имя» над полем ввода; пусто, если ни на что не отвечают. */
import { type Message } from "@shop/core/types";
import { ReplyStrip } from "@shop/ui/chat/reply";
import { useT } from "@/i18n/context";

export function ReplyTo({ msg, onCancel }: { msg: Message | null; onCancel: () => void }) {
  const t = useT();
  if (!msg) return null;
  return (
    <ReplyStrip
      title={t("chat.replyTo", { name: msg.senderName || t("chat.reply.fallbackSender") })}
      text={msg.text ?? (msg.type === "PHOTO" ? t("chat.attachment.photo") : t("chat.attachment.file"))}
      cancelLabel={t("chat.cancelReply")}
      onCancel={onCancel}
    />
  );
}
