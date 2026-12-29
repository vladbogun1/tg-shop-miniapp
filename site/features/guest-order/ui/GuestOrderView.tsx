"use client";

/**
 * /o/<id> — the order of a customer who did not sign in. The browser it was placed in opens it by its cookie; any
 * other one needs the link from a letter and the end of the phone number. Inside is the ordinary order screen
 * (features/orders) with a guest's access, and above it — where the letters go.
 */
import { useMemo } from "react";
import { OrderDetailView } from "@/features/orders";
import { useGuestT } from "@/i18n/guest-order";
import { guestApi } from "@/lib/guest-api";
import { OrderAccessProvider } from "@/lib/order-access";
import { guestOrderPath } from "@/lib/order-paths";
import { readWhenSeen } from "@/lib/read-when-seen";
import { useGuestOrderGate, useLinkToken } from "../queries";
import { EnterOrder } from "./EnterOrder";
import { LetterPanel } from "./LetterPanel";
import { LinkProblem } from "./LinkProblem";
import { InAccount, ToAccountPanel } from "./ToAccountPanel";

export function GuestOrderView({ id }: { id: string }) {
  const access = useMemo(() => {
    const api = guestApi.order(id);
    // Reading the chat here cancels the letter about it, and the chat is at the bottom of a long page.
    let shown: number | undefined;
    const markRead = (_: string, upTo?: number) => {
      shown = upTo;
      return readWhenSeen(document.getElementById("chat"), () => api.markRead(id, shown));
    };
    return { api: { ...api, markRead }, page: guestOrderPath, guest: true };
  }, [id]);
  return (
    <OrderAccessProvider value={access}>
      <div className="container-site max-w-[1000px] pt-8">
        <Content id={id} />
      </div>
    </OrderAccessProvider>
  );
}

function Content({ id }: { id: string }) {
  const t = useGuestT();
  const token = useLinkToken(id);
  const gate = useGuestOrderGate(id);
  if (gate === "loading" || token === undefined) return <div className="shimmer h-64" aria-busy="true" />;
  if (gate === "linked") return <InAccount id={id} />;
  if (gate === "closed") return token ? <EnterOrder key={token} id={id} token={token} /> : <LinkProblem kind="closed" />;
  return (
    <>
      <h1 className="sr-only">{t("guest.page.title")}</h1>
      <LetterPanel id={id} />
      <ToAccountPanel id={id} />
      <OrderDetailView id={id} />
    </>
  );
}
