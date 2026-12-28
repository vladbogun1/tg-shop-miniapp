"use client";

/** Текст сообщения в админке: реквизиты и телефоны копируются, товар и заказ открываются в админке. */
import { useRouter } from "next/navigation";
import type { OrderToken } from "@shop/core/chat-text";
import { money } from "@shop/core/money";
import type { StorefrontProduct } from "@shop/core/site";
import { ChatText, ProductLinkCard, type ChatTextTexts } from "@shop/ui/chat";
import { toast } from "@shop/ui/toast";
import { useAdminSearchOnce } from "@/features/search";
import { apiGet } from "@/lib/http";
import { Image } from "@/lib/image";

const TEXTS: ChatTextTexts = {
  copy: (label) => `Скопировать: ${label}`,
  copied: "Скопировано",
  copyFailed: "Не удалось скопировать",
  track: "Отследить",
  kind: {
    iban: "IBAN",
    card: "Номер карты",
    ttn: "Номер ТТН",
    taxId: "Код получателя",
    phone: "Телефон",
    recipient: "Получатель",
    purpose: "Назначение платежа",
    promo: "Промокод",
    code: "Код",
  },
};

const productBySlug = (slug: string) => apiGet<StorefrontProduct>(`/api/public/products/by-slug/${encodeURIComponent(slug)}`);

/** Заказ ищем по нажатию, а не заранее: номеров в переписке много, открывают единицы. */
function OrderRef({ token }: { token: OrderToken }) {
  const router = useRouter();
  const find = useAdminSearchOnce();
  const open = async () => {
    const r = await find(token.short).catch(() => null);
    const hits = r?.orders.filter((o) => o.id.toLowerCase().startsWith(token.short)) ?? [];
    if (hits.length === 1) router.push(`/orders/${hits[0].id}`);
    else toast.error(r ? "Заказ с таким номером не найден" : "Не удалось найти заказ");
  };
  return (
    <button type="button" data-analytics="chat-order" title="Открыть заказ" onClick={() => void open()} className="inline font-semibold text-[var(--accent-hi)] underline underline-offset-2">
      {token.raw}
    </button>
  );
}

export function ChatMessageText({ text }: { text: string }) {
  const router = useRouter();
  return (
    <ChatText
      text={text}
      texts={TEXTS}
      renderOrder={(token) => <OrderRef token={token} />}
      renderProduct={(link, fallback) => (
        <ProductLinkCard
          slug={link.product ?? ""}
          lang="ru"
          fetchProduct={productBySlug}
          fallback={fallback}
          image={(p) => <Image src={p.images?.[0]?.url} alt="" size={160} className="h-16 w-16" />}
          price={(p) => money(p.priceMinor, p.currency)}
          href={(p) => `/products?edit=${p.id}`}
          onOpen={(p) => router.push(`/products?edit=${p.id}`)}
        />
      )}
    />
  );
}
