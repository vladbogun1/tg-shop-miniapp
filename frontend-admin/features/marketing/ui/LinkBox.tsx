"use client";

import { Check, Copy, Download, QrCode as QrIcon } from "lucide-react";
import { useRef, useState } from "react";
import { Button } from "@shop/ui/admin-button";
import { toast } from "@shop/ui/toast";
import { copyText } from "@/components/ui/CopyButton";
import { QrCode } from "@/components/ui/QrCode";
import { PLACEMENT } from "../model/placement";
import type { AdLink } from "../model/types";
import { downloadQr } from "./download-qr";

/**
 * Готовая ссылка: адрес целиком (его видно и можно выделить руками, если буфер недоступен), «Копировать»,
 * куда вставить и QR-код.
 */
export function LinkBox({ link, copied: copiedAtStart = false }: { link: AdLink; copied?: boolean }) {
  const [copied, setCopied] = useState(copiedAtStart);
  const [qr, setQr] = useState(link.placement === "QR");
  const field = useRef<HTMLTextAreaElement>(null);
  const qrBox = useRef<HTMLDivElement>(null);
  if (!link.url) {
    return <p className="text-[13px] text-[var(--text-muted)]">Адрес не собрать: того, что открывала ссылка, больше нет в магазине.</p>;
  }
  const url = link.url;

  async function copy() {
    const ok = await copyText(url);
    setCopied(ok);
    if (ok) return;
    field.current?.focus();
    field.current?.select();
    toast.error("Браузер не дал скопировать. Адрес выделен: скопируйте его сами");
  }

  return (
    <div className="flex min-w-0 flex-col gap-3">
      <textarea
        ref={field}
        readOnly
        rows={3}
        value={url}
        aria-label="Адрес ссылки"
        onFocus={(e) => e.currentTarget.select()}
        className="card-2 w-full resize-none break-all px-3 py-2 font-mono text-[12.5px] leading-relaxed text-[var(--text)] outline-none focus:border-[var(--accent)]"
      />
      <div className="flex flex-wrap gap-2">
        <Button variant="accent" icon={copied ? <Check className="h-4 w-4" /> : <Copy className="h-4 w-4" />} onClick={() => void copy()}>
          {copied ? "Скопировано" : "Копировать"}
        </Button>
        <Button icon={<QrIcon className="h-4 w-4" />} aria-expanded={qr} onClick={() => setQr((v) => !v)}>
          QR-код
        </Button>
      </div>
      <p className="text-[13px] leading-snug text-[var(--text-muted)]">{PLACEMENT[link.placement].paste}</p>
      {qr && (
        <div className="flex flex-col items-start gap-2">
          <div ref={qrBox}>
            <QrCode value={url} size={200} label={`QR-код ссылки «${link.name}»`} />
          </div>
          <Button size="sm" icon={<Download className="h-4 w-4" />} onClick={() => downloadQr(qrBox.current?.querySelector("svg"), link.code)}>
            Скачать картинку
          </Button>
        </div>
      )}
    </div>
  );
}
