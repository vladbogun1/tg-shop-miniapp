"use client";

import { useState, type ReactNode } from "react";
import { Button } from "@shop/ui/admin-button";
import { Modal } from "@shop/ui/overlay";
import { ReasonField } from "./ReasonField";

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
        <ReasonField reasons={reasons} value={reason} onChange={setReason} />
      </div>
    </Modal>
  );
}
