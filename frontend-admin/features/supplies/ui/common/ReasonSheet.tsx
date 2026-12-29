"use client";

import { useState, type ReactNode } from "react";
import { cn } from "@/lib/cn";
import { Button } from "@shop/ui/admin-button";
import { Modal } from "@shop/ui/overlay";

const REASON_MAX = 500;

interface Props {
  title: string;
  /** Что именно изменится. */
  children: ReactNode;
  /** Частые причины: одно нажатие вместо набора. */
  reasons: readonly string[];
  action: string;
  /** Обычно это отмена; «оставить скрытым» — не опасное действие. */
  variant?: "danger" | "accent";
  busy: boolean;
  onSay(reason: string): void;
  onClose(): void;
}

/** Отмена чего-то уже сделанного: причина остаётся в истории, поэтому без неё нельзя. */
export function ReasonSheet({ title, children, reasons, action, variant = "danger", busy, onSay, onClose }: Props) {
  const [reason, setReason] = useState("");
  const why = reason.trim();
  return (
    <Modal
      open
      onClose={onClose}
      title={title}
      size="dialog"
      backClose="supply-reason"
      footer={
        <Button variant={variant} size="lg" className="w-full" disabled={why === ""} loading={busy} onClick={() => onSay(why)}>
          {action}
        </Button>
      }
    >
      <div className="flex flex-col gap-3 text-[14px] leading-snug">
        <div className="text-[var(--text-muted)]">{children}</div>
        <div role="group" aria-label="Причина" className="flex flex-wrap gap-2">
          {reasons.map((r) => (
            <button
              key={r}
              type="button"
              aria-pressed={reason === r}
              onClick={() => setReason(r)}
              className={cn("focusable min-h-11 rounded-[var(--r-md)] border border-[var(--line-strong)] bg-[var(--surface-2)] px-3 py-2 text-left hover:bg-[var(--surface-hover)]", reason === r && "border-[var(--accent)]")}
            >
              {r}
            </button>
          ))}
        </div>
        <textarea
          value={reason}
          maxLength={REASON_MAX}
          rows={2}
          onChange={(e) => setReason(e.target.value)}
          aria-label="Причина своими словами"
          placeholder="Причина своими словами"
          className="focusable w-full resize-none rounded-[var(--r-md)] border border-[var(--line-strong)] bg-[var(--surface-2)] px-3 py-2.5 text-[16px]"
        />
      </div>
    </Modal>
  );
}
