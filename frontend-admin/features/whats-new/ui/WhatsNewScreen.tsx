"use client";

import { Newspaper } from "lucide-react";
import { useEffect, useState } from "react";
import type { Schemas } from "@shop/core/api/schemas";
import { Button } from "@shop/ui/admin-button";
import { PageHeader } from "@/components/layout/PageHeader";
import { EmptyState } from "@/components/ui/EmptyState";
import { QueryState } from "@/components/ui/QueryState";
import { useMarkReleasesSeen, useReleaseNotes } from "../queries";
import { NoteCard } from "./NoteCard";

const PAGE = 20;

/** «Что нового»: все обновления магазина, новые сверху. Открыл страницу — значит, прочитал. */
export function WhatsNewScreen() {
  const [limit, setLimit] = useState(PAGE);
  const { data, isLoading, isError, error, refetch, isFetching } = useReleaseNotes(limit);
  return (
    <>
      <PageHeader title="Что нового" subtitle="Что изменилось в магазине с каждым обновлением" />
      <QueryState isLoading={isLoading} isError={isError} error={error} refetch={refetch}>
        {data && <Notes data={data} loadingMore={isFetching} onMore={() => setLimit((n) => n + PAGE)} />}
      </QueryState>
    </>
  );
}

function Notes({ data, loadingMore, onMore }: { data: Schemas["ReleaseNotesDto"]; loadingMore: boolean; onMore: () => void }) {
  const { notes, lastId, hasMore } = data;
  // Что было новым при открытии: «показать ещё» перезапрашивает список, где всё уже прочитано.
  const [freshAtOpen] = useState(() => new Set(notes.filter((n) => n.unseen).map((n) => n.version)));
  const { mutate: markSeen } = useMarkReleasesSeen();

  useEffect(() => {
    if (lastId > 0) markSeen(lastId);
  }, [lastId, markSeen]);

  if (notes.length === 0) {
    return <EmptyState icon={Newspaper} title="Пока пусто" description="Описание появится здесь после следующего обновления магазина." />;
  }
  return (
    <div className="flex max-w-[860px] flex-col gap-3">
      {notes.map((n, i) => {
        const fresh = n.unseen || freshAtOpen.has(n.version);
        return <NoteCard key={n.version} note={n} fresh={fresh} defaultOpen={i === 0 || fresh} />;
      })}
      {hasMore && (
        <Button variant="ghost" className="self-center" loading={loadingMore} onClick={onMore}>
          Показать ещё
        </Button>
      )}
    </div>
  );
}
