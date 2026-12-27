"use client";

/**
 * Текст сообщения чата: реквизиты, ТТН, коды — строки, которые копируются нажатием; ссылки открываются; ссылка на
 * товар и номер заказа — через слоты приложения. Один на Mini App, сайт и админку; разбор — `@shop/core/chat-text`.
 *
 * У каждой кнопки и ссылки обязателен `data-analytics`: без него журнал кликов берёт подпись из текста элемента
 * (`tap.ts`), и номера карт и телефоны уехали бы в аналитику.
 */
import { Check, Copy, ExternalLink } from "lucide-react";
import { Fragment, useEffect, useMemo, useRef, useState, type MouseEvent, type ReactNode } from "react";
import { chatBlocks, type ChatToken, type CopyKind, type CopyToken, type LinkToken, type OrderToken } from "@shop/core/chat-text";
import { npTrackingUrl } from "@shop/core/np-tracking";
import { copyText } from "../copy-text";
import { toast } from "../toast";

export interface ChatTextTexts {
  /** «Скопировать: {label}» — имя кнопки для читалок. */
  copy: (label: string) => string;
  copied: string;
  copyFailed: string;
  track: string;
  /** Подпись значения, если автор её не написал. */
  kind: Record<CopyKind, string>;
}

export interface ChatTextProps {
  text: string;
  texts: ChatTextTexts;
  /** Mini App: открыть ссылку поверх приложения. Без него — обычная новая вкладка. */
  onOpenLink?: (url: string) => void;
  /** Отклик на нажатие (вибрация в Telegram). */
  onTap?: () => void;
  renderProduct: (link: LinkToken, fallback: ReactNode) => ReactNode;
  renderOrder: (token: OrderToken) => ReactNode;
}

const COPIED_MS = 1600;

function useCopy({ texts, onTap }: Pick<ChatTextProps, "texts" | "onTap">) {
  const [copied, setCopied] = useState(false);
  const timer = useRef<number | undefined>(undefined);
  useEffect(() => () => window.clearTimeout(timer.current), []);
  const copy = async (value: string) => {
    onTap?.();
    if (!(await copyText(value))) {
      toast.error(texts.copyFailed);
      return;
    }
    setCopied(true);
    window.clearTimeout(timer.current);
    timer.current = window.setTimeout(() => setCopied(false), COPIED_MS);
  };
  return { copied, copy };
}

function CopyIcon({ copied }: { copied: boolean }) {
  return copied ? (
    <Check className="h-4 w-4 shrink-0 text-[var(--ok)]" strokeWidth={2.75} aria-hidden />
  ) : (
    <Copy className="h-4 w-4 shrink-0 text-[var(--muted)]" strokeWidth={2.25} aria-hidden />
  );
}

/** Значение на всю ширину сообщения: подпись сверху, само значение, значок копирования. */
function CopyRow({ token, label, ...p }: { token: CopyToken; label: string | null } & ChatTextProps) {
  const { copied, copy } = useCopy(p);
  const name = label ?? p.texts.kind[token.kind];
  return (
    <button
      type="button"
      data-analytics={`chat-copy:${token.kind}`}
      aria-label={p.texts.copy(`${name}: ${token.raw}`)}
      onClick={() => void copy(token.value)}
      className="flex min-h-11 w-full items-center gap-2 rounded-[var(--r,6px)] border border-[var(--line)] bg-[rgba(0,0,0,.22)] px-2.5 py-1.5 text-left transition-colors hover:border-[var(--accent)] active:bg-[rgba(0,0,0,.38)]"
    >
      <span className="min-w-0 flex-1">
        <span className="block text-[11px] leading-tight text-[var(--muted)]" aria-live="polite">
          {copied ? p.texts.copied : name}
        </span>
        <span className="block select-text break-words text-[14px] font-semibold leading-snug tabular-nums [overflow-wrap:anywhere]">
          {token.raw}
        </span>
      </span>
      <CopyIcon copied={copied} />
    </button>
  );
}

/** Значение внутри предложения. */
function CopyInline({ token, ...p }: { token: CopyToken } & ChatTextProps) {
  const { copied, copy } = useCopy(p);
  return (
    <button
      type="button"
      data-analytics={`chat-copy:${token.kind}`}
      aria-label={p.texts.copy(`${p.texts.kind[token.kind]}: ${token.raw}`)}
      onClick={() => void copy(token.value)}
      className="inline select-text text-left font-semibold tabular-nums underline decoration-dotted decoration-[var(--muted)] underline-offset-[3px] hover:decoration-[var(--accent)]"
    >
      {token.raw}
      <span className="ml-1 inline-block align-[-2px]">
        <CopyIcon copied={copied} />
      </span>
      <span className="sr-only" aria-live="polite">
        {copied ? p.texts.copied : ""}
      </span>
    </button>
  );
}

function ChatLink({ url, analytics, className, onOpenLink, children }: { url: string; analytics: string; className: string; children: ReactNode } & Pick<ChatTextProps, "onOpenLink">) {
  const onClick = (e: MouseEvent) => {
    if (!onOpenLink) return;
    e.preventDefault();
    onOpenLink(url);
  };
  return (
    <a href={url} target="_blank" rel="noopener noreferrer" data-analytics={analytics} onClick={onClick} className={className}>
      {children}
    </a>
  );
}

function InlineLink({ link, onOpenLink }: { link: LinkToken } & Pick<ChatTextProps, "onOpenLink">) {
  return (
    <ChatLink
      url={link.url}
      analytics="chat-link"
      onOpenLink={onOpenLink}
      className="font-medium text-[var(--accent-hi)] underline underline-offset-2 [overflow-wrap:anywhere]"
    >
      {link.raw}
    </ChatLink>
  );
}

function TrackLink({ ttn, texts, onOpenLink }: { ttn: string } & Pick<ChatTextProps, "texts" | "onOpenLink">) {
  return (
    <ChatLink
      url={npTrackingUrl(ttn)}
      analytics="chat-track"
      onOpenLink={onOpenLink}
      className="inline-flex min-h-9 items-center gap-1.5 self-start text-[13px] font-semibold text-[var(--accent-hi)]"
    >
      <ExternalLink className="h-3.5 w-3.5" strokeWidth={2.25} aria-hidden />
      {texts.track}
    </ChatLink>
  );
}

function Token({ token, ...p }: { token: ChatToken } & ChatTextProps) {
  if (token.type === "copy") return <CopyInline token={token} {...p} />;
  if (token.type === "link") return <InlineLink link={token} onOpenLink={p.onOpenLink} />;
  if (token.type === "order") return <>{p.renderOrder(token)}</>;
  return <>{token.raw}</>;
}

const ttnsOf = (tokens: ChatToken[]): string[] =>
  Array.from(new Set(tokens.flatMap((t) => (t.type === "copy" && t.kind === "ttn" ? [t.value] : []))));

export function ChatText(props: ChatTextProps) {
  const blocks = useMemo(() => chatBlocks(props.text), [props.text]);
  const tracks = (tokens: ChatToken[]) => ttnsOf(tokens).map((ttn) => <TrackLink key={ttn} ttn={ttn} {...props} />);
  return (
    <div className="flex flex-col gap-1.5 text-[14px] leading-snug">
      {blocks.map((b, i) => {
        if (b.type === "row") {
          return (
            <Fragment key={i}>
              <CopyRow token={b.token} label={b.label} {...props} />
              {tracks([b.token])}
            </Fragment>
          );
        }
        if (b.type === "product") {
          return <Fragment key={i}>{props.renderProduct(b.link, <InlineLink link={b.link} onOpenLink={props.onOpenLink} />)}</Fragment>;
        }
        return (
          <Fragment key={i}>
            <div className="whitespace-pre-wrap break-words">
              {b.tokens.map((t, j) => (
                <Token key={j} token={t} {...props} />
              ))}
            </div>
            {tracks(b.tokens)}
          </Fragment>
        );
      })}
    </div>
  );
}
