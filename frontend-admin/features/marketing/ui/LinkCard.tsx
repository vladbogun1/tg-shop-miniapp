"use client";

import { Archive, ArchiveRestore, Check, Copy, CopyPlus, Wallet } from "lucide-react";
import Link from "next/link";
import { useState } from "react";
import { Button } from "@shop/ui/admin-button";
import { toast } from "@shop/ui/toast";
import { ActionMenu, type MenuItem } from "@/components/ui/ActionMenu";
import { copyText } from "@/components/ui/CopyButton";
import type { AdminProduct } from "@/features/product";
import { cn } from "@/lib/cn";
import { PLACEMENT } from "../model/placement";
import type { AdLink, AdMoney, AdRow } from "../model/types";
import { verdictOf } from "../model/verdict";
import { useUpdateAdLink } from "../queries";
import { FunnelFigures, MoneyFigures, targetProblem, VerdictBadge, Warning } from "./bits";

interface Props {
  link: AdLink;
  row: AdRow;
  /** null — денег этому админу не видно. */
  money: AdMoney | null;
  product: AdminProduct | undefined;
  onSpend: () => void;
  onRepeat: () => void;
}

function CopyLink({ url }: { url: string }) {
  const [done, setDone] = useState(false);
  return (
    <Button
      size="sm"
      icon={done ? <Check className="h-4 w-4 text-[var(--ok)]" /> : <Copy className="h-4 w-4" />}
      onClick={() =>
        void copyText(url).then((ok) => {
          if (!ok) return toast.error("Не скопировалось. Откройте ссылку и скопируйте адрес руками");
          setDone(true);
          setTimeout(() => setDone(false), 1500);
        })
      }
    >
      {done ? "Скопировано" : "Копировать"}
    </Button>
  );
}

/** Одна ссылка в списке: вывод словами, воронка, деньги и частые действия. */
export function LinkCard({ link, row, money, product, onSpend, onRepeat }: Props) {
  const update = useUpdateAdLink();
  const verdict = verdictOf({ row, money, paid: PLACEMENT[link.placement].paid });
  const problem = targetProblem(link, product);
  const items: MenuItem[] = [
    { key: "repeat", label: "Ещё одна такая же", icon: <CopyPlus className="h-4 w-4" />, onSelect: onRepeat },
    {
      key: "archive",
      label: link.archived ? "Вернуть из архива" : "В архив",
      icon: link.archived ? <ArchiveRestore className="h-4 w-4" /> : <Archive className="h-4 w-4" />,
      onSelect: () => update.mutate({ code: link.code, patch: { archived: !link.archived } }),
    },
  ];
  return (
    <article className={cn("card flex min-w-0 flex-col gap-3 p-4", link.archived && "opacity-75")}>
      <div className="flex min-w-0 items-start gap-3">
        <div className="min-w-0 flex-1">
          <Link href={`/ads/${link.code}`} className="focusable block break-words text-[15px] font-semibold leading-snug text-[var(--ink)] hover:text-[var(--accent-hi)]">
            {link.name}
          </Link>
          <p className="mt-0.5 text-[12.5px] text-[var(--text-muted)]">{link.system ? "Переходы из TikTok по ссылкам без нашей метки" : PLACEMENT[link.placement].label}</p>
        </div>
        <VerdictBadge verdict={verdict} />
      </div>
      <p className="text-[13px] leading-snug text-[var(--text-muted)]">{verdict.text}</p>
      {problem && <Warning text={problem} />}
      <div className="grid min-w-0 grid-cols-2 gap-2 sm:grid-cols-4">
        <FunnelFigures row={row} />
        {money && <MoneyFigures m={money} />}
      </div>
      <div className="mt-auto flex flex-wrap items-center gap-2">
        {link.url && <CopyLink url={link.url} />}
        {money && (
          <Button size="sm" icon={<Wallet className="h-4 w-4" />} onClick={onSpend}>
            Расход
          </Button>
        )}
        {!link.system && (
          <div className="ml-auto">
            <ActionMenu title={link.name} label={`Действия: ${link.name}`} items={items} busy={update.isPending} />
          </div>
        )}
      </div>
    </article>
  );
}
