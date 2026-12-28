"use client";

/** Текст сообщения в Mini App: ссылки — поверх приложения, товар и заказ — внутри него. */
import Link from "next/link";
import { useRouter } from "next/navigation";
import type { OrderToken } from "@shop/core/chat-text";
import { chatTexts } from "@shop/customer/chat/texts";
import { useOrderRef } from "@shop/customer/chat/use-order-ref";
import { ChatText, ProductLinkCard } from "@shop/ui/chat";
import { useI18n } from "@/i18n/context";
import { customerApi } from "@/lib/api";
import { Image } from "@/lib/image";
import { money } from "@/lib/money";
import { haptic, openChatLink } from "@/platform/telegram";

function OrderRef({ token }: { token: OrderToken }) {
  const { t } = useI18n();
  const id = useOrderRef(token.short, customerApi.getOrders);
  if (!id) return <>{token.raw}</>;
  return (
    <Link href={`/account/orders/${id}`} data-analytics="chat-order" aria-label={t("chat.openOrder", { id: token.short })} className="font-semibold text-[var(--accent-hi)] underline underline-offset-2">
      {token.raw}
    </Link>
  );
}

export function ChatMessageText({ text }: { text: string }) {
  const { t, locale } = useI18n();
  const router = useRouter();
  return (
    <ChatText
      text={text}
      texts={chatTexts(t)}
      onOpenLink={openChatLink}
      onTap={haptic}
      renderOrder={(token) => <OrderRef token={token} />}
      renderProduct={(link, fallback) => (
        <ProductLinkCard
          slug={link.product ?? ""}
          lang={locale}
          fetchProduct={customerApi.getProductBySlug}
          fallback={fallback}
          image={(p) => <Image src={p.images?.[0]?.url} alt="" size={160} className="h-16 w-16" />}
          price={(p) => money(p.priceMinor, p.currency)}
          href={(p) => `/?product=${p.id}`}
          onOpen={(p) => router.push(`/?product=${p.id}`)}
        />
      )}
    />
  );
}
