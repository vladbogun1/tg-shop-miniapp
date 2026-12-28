"use client";

/** Поле сообщения чата заказа: текст и одна картинка (выбор файла или вставка из буфера). */
import { ImagePlus, Send } from "lucide-react";
import { useCallback, useEffect, useRef, useState, type ReactNode } from "react";
import { type SendMessageRequest } from "@shop/core/types";
import { useT } from "@/i18n/context";
import { useOrderAccess } from "@/lib/order-access";

export function Composer({ onSend, reply }: { onSend: (req: SendMessageRequest) => Promise<void>; reply?: ReactNode }) {
  const t = useT();
  const { api } = useOrderAccess();
  const [text, setText] = useState("");
  const [sending, setSending] = useState(false);
  const [uploading, setUploading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const fileRef = useRef<HTMLInputElement>(null);
  const taRef = useRef<HTMLTextAreaElement>(null);

  useEffect(() => {
    const ta = taRef.current;
    if (!ta) return;
    ta.style.height = "auto";
    ta.style.height = `${Math.min(ta.scrollHeight, 140)}px`;
  }, [text]);

  async function sendText() {
    const body = text.trim();
    if (!body || sending) return;
    setSending(true);
    setError(null);
    try {
      await onSend({ type: "TEXT", text: body });
      setText("");
    } catch {
      setError(t("chat.sendFailed"));
    } finally {
      setSending(false);
    }
  }

  const uploadAndSend = useCallback(
    async (file: File) => {
      if (!file.type.startsWith("image/")) {
        setError(t("chat.imagesOnly"));
        return;
      }
      setUploading(true);
      setError(null);
      try {
        const { url } = await api.uploadAttachment(file);
        await onSend({ type: "PHOTO", attachmentUrl: url, fileName: file.name, mimeType: file.type, text: text.trim() || undefined });
        setText("");
      } catch {
        setError(t("chat.uploadFailed"));
      } finally {
        setUploading(false);
      }
    },
    [api, onSend, text, t]
  );

  return (
    <div className="border-t border-[var(--line)] bg-[var(--surface)] px-3 py-3">
      {reply}
      {error && <p className="mb-1.5 px-1 text-[12px] font-semibold text-[var(--danger)]">{error}</p>}
      <div className="flex items-end gap-2">
        <button
          type="button"
          aria-label={t("chat.attach")}
          title={t("chat.attach")}
          disabled={uploading}
          onClick={() => fileRef.current?.click()}
          className="grid h-11 w-11 shrink-0 place-items-center rounded-[var(--r)] border border-[var(--line-strong)] bg-[var(--surface-2)] text-[var(--muted)] transition-colors hover:text-[var(--ink)] active:scale-[.96] disabled:opacity-40"
        >
          <ImagePlus className={`h-5 w-5 ${uploading ? "animate-pulse" : ""}`} strokeWidth={2} />
        </button>
        <input
          ref={fileRef}
          type="file"
          hidden
          accept="image/*"
          onChange={(e) => {
            const f = e.target.files?.[0];
            e.target.value = "";
            if (f) void uploadAndSend(f);
          }}
        />
        <textarea
          ref={taRef}
          value={text}
          onChange={(e) => setText(e.target.value)}
          onPaste={(e) => {
            const item = Array.from(e.clipboardData.items).find((it) => it.type.startsWith("image/"));
            const file = item?.getAsFile();
            if (!file) return;
            e.preventDefault();
            void uploadAndSend(file);
          }}
          onKeyDown={(e) => {
            if (e.key === "Enter" && !e.shiftKey) {
              e.preventDefault();
              void sendText();
            }
          }}
          rows={1}
          aria-label={t("chat.placeholder")}
          placeholder={t("chat.placeholder")}
          className="max-h-[140px] min-h-[44px] flex-1 resize-none rounded-[var(--r)] border border-[var(--line)] bg-[var(--surface-2)] px-3.5 py-2.5 text-[15px] text-[var(--ink)] outline-none placeholder:text-[var(--faint)] focus:border-[var(--accent)]"
        />
        <button
          type="button"
          aria-label={t("chat.send")}
          title={t("chat.send")}
          disabled={!text.trim() || sending}
          onClick={() => void sendText()}
          className="chamfer grid h-11 w-11 shrink-0 place-items-center bg-[var(--accent)] text-[var(--accent-ink)] transition-colors [--chamfer:7px] hover:bg-[var(--accent-hi)] active:scale-[.96] disabled:opacity-40"
        >
          <Send className="h-5 w-5" strokeWidth={2.25} />
        </button>
      </div>
    </div>
  );
}
