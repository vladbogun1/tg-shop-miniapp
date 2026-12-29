"use client";

/** Текст сообщения на сайте: ссылки — в новой вкладке, товар и заказ — страницы сайта. */
import Link from "next/link";
import { useRouter } from "next/navigation";
import type { OrderToken } from "@shop/core/chat-text";
import { chatTexts } from "@shop/customer/chat/texts";
import { useOrderRef } from "@shop/customer/chat/use-order-ref";
import { ChatText, ProductLinkCard } from "@shop/ui/chat";
import { useI18n } from "@/i18n/context";
import { api } from "@/lib/api";
import { Image } from "@/lib/image";
import { useOrderAccess } from "@/lib/order-access";
import { useFmt } from "@/lib/use-fmt";

function OrderRef({ token }: { token: OrderToken }) {
  const { t, href } = useI18n();
  const id = useOrderRef(token.short, api.orders);
  if (!id) return <>{token.raw}</>;
  return (
    <Link href={href(`/account/orders/${id}`)} data-analytics="chat-order" aria-label={t("chat.openOrder", { id: token.short })} className="font-semibold text-[var(--accent-hi)] underline underline-offset-2">
      {token.raw}
    </Link>
  );
}

export function ChatMessageText({ text }: { text: string }) {
  const { t, locale, href } = useI18n();
  const fmt = useFmt();
  const router = useRouter();
  // Без входа списка заказов нет: номер остаётся текстом.
  const { guest } = useOrderAccess();
  return (
    <ChatText
      text={text}
      texts={chatTexts(t)}
      renderOrder={(token) => (guest ? token.raw : <OrderRef token={token} />)}
      renderProduct={(link, fallback) => (
        <ProductLinkCard
          slug={link.product ?? ""}
          lang={locale}
          fetchProduct={api.productBySlug}
          fallback={fallback}
          image={(p) => <Image src={p.images?.[0]?.url} alt="" size={160} className="h-16 w-16" />}
          price={(p) => fmt.money(p.priceMinor, p.currency)}
          href={() => href(`/product/${link.product}`)}
          onOpen={() => router.push(href(`/product/${link.product}`))}
        />
      )}
    />
  );
}
