"use client";

/**
 * StatusChangeModal — asks for what a transition needs before it is applied:
 *  - SHIPPED   → tracking number (ТТН, required for Nova Poshta; format checked as a hint) — a pickup needs none
 *  - REJECTED  → reason from the fixed list (+ optional text; required for "Другое") and restock;
 *                of a SHIPPED order also «посылка едет назад» (stock returns with «Посылка вернулась»)
 *  - DELIVERED → an explicit confirmation: it also marks the order fully paid and notifies the customer
 *
 * The form belongs to ONE order: every open resets it (a ТТН typed for order A and cancelled used
 * to pre-fill order B), and it is cleared only after the server accepted the change — a failed
 * request keeps what was typed. Without an order the confirm button is disabled and says why.
 */
import { useLayoutEffect, useState } from "react";
import { useOnDepsChange } from "@shop/ui/use-on-change";
import type { OrderStatus } from "@shop/core/types";
import { BACK_REASONS, buildStatusPayload, cleanTtn, isStatusInvalid, ttnLooksWrong, ttnNeeded } from "../../model/status-change";
import type { RejectReasonCode } from "../../model/status";
import type { StatusChangeBody } from "../../api";
import { useForm } from "@shop/ui/form";
import { Modal, ModalCancel } from "@shop/ui/overlay";
import { Button } from "@shop/ui/admin-button";
import {
  DeliveredNote,
  NoOrderNote,
  PlainConfirm,
  ReasonFields,
  StatusTitle,
  TtnField,
  type RejectState,
  type StatusForm,
  type StatusTargetOrder,
} from "./status-change-parts";

export type StatusChangePayload = StatusChangeBody;
export type { StatusTargetOrder };

interface Props {
  open: boolean;
  target: OrderStatus | null;
  order: StatusTargetOrder | null;
  onClose: () => void;
  /** Resolves true when the server accepted the change (the modal is then closed by the caller). */
  onConfirm: (payload: StatusChangePayload) => Promise<boolean> | boolean | void;
  loading?: boolean;
  /** «Посылка едет назад» ticked from the start (a card dropped on «Едет назад»). */
  initialInTransit?: boolean;
  /** The reason picked from the start («Внимание» → «Посылки» → «Едет назад»). */
  initialCode?: RejectReasonCode;
}

/** The part of the window that depends on the transition: ТТН, reason + restock, confirmation text. */
function StatusBody(props: {
  target: OrderStatus;
  order: StatusTargetOrder | null;
  form: StatusForm;
  needsTtn: boolean;
  ttnWrong: boolean;
  shippedReject: boolean;
  state: RejectState;
  onPick: (r: RejectReasonCode) => void;
  onRestock: (v: boolean) => void;
  onInTransit: (v: boolean) => void;
  onEnter: () => void;
}) {
  const { target, order, form } = props;
  return (
    <>
      {!order && <NoOrderNote />}
      {target === "SHIPPED" && props.needsTtn && <TtnField form={form} looksWrong={props.ttnWrong} onEnter={props.onEnter} />}
      {target === "SHIPPED" && !props.needsTtn && (
        <p className="text-[14px] text-[var(--text-muted)]">Самовывоз — ТТН не нужна. Перевести заказ в «Отправлен»?</p>
      )}
      {target === "REJECTED" && (
        <ReasonFields
          form={form}
          order={order}
          state={props.state}
          shippedReject={props.shippedReject}
          onPick={props.onPick}
          onRestock={props.onRestock}
          onInTransit={props.onInTransit}
        />
      )}
      {target === "DELIVERED" && <DeliveredNote order={order} />}
      {target !== "SHIPPED" && target !== "REJECTED" && target !== "DELIVERED" && <PlainConfirm target={target} />}
    </>
  );
}

export function StatusChangeModal({ open, target, order, onClose, onConfirm, loading, initialInTransit, initialCode }: Props) {
  const form = useForm<{ ttn: string; reason: string }>({ defaultValues: { ttn: "", reason: "" } });
  const { reset } = form;
  const { ttn, reason } = form.watch();
  const [code, setCode] = useState<RejectReasonCode | null>(null);
  const [restock, setRestock] = useState(true);
  const [inTransit, setInTransit] = useState(false);

  // A fresh form for every open, target and order.
  const orderId = order?.id ?? null;
  useLayoutEffect(() => {
    if (!open) return;
    reset({ ttn: "", reason: "" });
  }, [open, target, orderId, initialInTransit, initialCode, reset]);
  useOnDepsChange([open, target, orderId, initialInTransit, initialCode], () => {
    if (!open) return;
    setCode(initialCode ?? null);
    setRestock(true);
    setInTransit(!!initialInTransit);
  });

  if (!target) return null;
  const needsTtn = ttnNeeded(target, order?.deliveryMethod);
  const needsReason = target === "REJECTED";
  const shippedReject = needsReason && order?.fromStatus === "SHIPPED";

  const ttnClean = cleanTtn(ttn);
  const invalid = isStatusInvalid({ hasOrder: !!order, needsTtn, ttnClean, needsReason, code, reason });
  const dirty = !!ttn.trim() || !!reason.trim() || code !== (initialCode ?? null);

  async function submit() {
    if (!target || invalid) return;
    await onConfirm(buildStatusPayload({ target, ttnClean, code, reason, restock, inTransit, shippedReject }));
    // Nothing is cleared here: on success the caller closes the modal (the next open resets the
    // form), on failure the admin keeps what they typed.
  }

  return (
    <Modal
      open={open}
      onClose={onClose}
      closeOnBackdrop={false}
      dirty={dirty}
      size="sm"
      title={<StatusTitle target={target} label={order?.label} />}
      footer={
        <>
          <ModalCancel />
          <Button variant={needsReason ? "danger" : "accent"} loading={loading} onClick={submit} disabled={invalid}>
            {!order ? "Заказ не выбран" : "Подтвердить"}
          </Button>
        </>
      }
    >
      <StatusBody
        target={target}
        order={order}
        form={form}
        needsTtn={needsTtn}
        ttnWrong={ttnLooksWrong(needsTtn, ttnClean)}
        shippedReject={shippedReject}
        state={{ code, restock, inTransit }}
        onPick={(r) => {
          setCode(r);
          if (shippedReject) setInTransit(BACK_REASONS.includes(r));
        }}
        onRestock={setRestock}
        onInTransit={setInTransit}
        onEnter={submit}
      />
    </Modal>
  );
}
