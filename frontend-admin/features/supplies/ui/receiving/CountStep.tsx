"use client";

/** Слепой пересчёт: человек говорит, сколько видит, а сколько ждали — узнает только на следующем шаге. */
import { PackageX, Plus, Search } from "lucide-react";
import { useState } from "react";
import { ActionMenu } from "@/components/ui/ActionMenu";
import { Input } from "@/components/ui/Input";
import { QueryState } from "@/components/ui/QueryState";
import { Button } from "@shop/ui/admin-button";
import { useConfirm } from "@shop/ui/confirm";
import { toast } from "@shop/ui/toast";
import { suppliesApi } from "../../api";
import { counted, countLines, countTarget, matches, recounted, said, UNKNOWN, type Counted, type CountLine, type FoundGoods } from "../../model/count";
import { positions, units } from "../../model/format";
import type { SupplyBoxHead, SupplySheet } from "../../model/types";
import { explain, useDesk } from "../../queries/desk";
import { useSheet, useStage } from "../../queries/receiving";
import { ActionBar } from "../common/ActionBar";
import { AddGoodsSheet } from "./AddGoodsSheet";
import { CountRow } from "./CountRow";
import { StageHeader } from "./StageHeader";

export function CountStep({ box }: { box: SupplyBoxHead }) {
  const [, setStage] = useStage();
  const sheet = useSheet(box.id);
  return (
    <>
      <StageHeader title="Пересчитайте товары" back="К поставке" onBack={() => setStage("order")} box={box} actions={<Menu box={box} />} />
      <QueryState isLoading={sheet.isLoading} isError={sheet.isError && !sheet.data} error={sheet.error} refetch={() => void sheet.refetch()} loadingLabel="Открываем коробку">
        {sheet.data && <Counting box={box} sheet={sheet.data} />}
      </QueryState>
    </>
  );
}

function Counting({ box, sheet }: { box: SupplyBoxHead; sheet: SupplySheet }) {
  const desk = useDesk();
  const [, setStage] = useStage();
  const [found, setFound] = useState<FoundGoods[]>([]);
  const [text, setText] = useState("");
  const [adding, setAdding] = useState(false);
  const [going, setGoing] = useState(false);

  const lines = countLines(sheet.rows, found, desk.lane.queue, box.id);
  const valueOf = (l: CountLine) => counted(desk.value("COUNT", countTarget(box.id, l.goods), l.said));
  const write = (l: CountLine, next: Counted | null) => desk.edit("COUNT", countTarget(box.id, l.goods), said(next), l.said);
  const values = lines.map(valueOf).filter((c) => c !== null);
  const total = values.reduce((n, c) => n + c.counted, 0);
  const shown = lines.filter((l) => matches(l, text));

  const add = (goods: FoundGoods) => {
    if (!lines.some((l) => l.goods === goods.goods)) setFound([...found, goods]);
    setText("");
    setAdding(false);
    window.requestAnimationFrame(() => document.getElementById(`count-${goods.goods}`)?.scrollIntoView({ block: "center" }));
  };
  const clear = (l: CountLine) => {
    if (valueOf(l)) write(l, null);
    setFound(found.filter((f) => f.goods !== l.goods));
  };
  const compare = async () => {
    setGoing(true);
    try {
      await desk.flush();
      setStage("receipt");
    } catch (e) {
      toast.error(explain(e));
    } finally {
      setGoing(false);
    }
  };

  return (
    <>
      <div className="panel mb-3 p-4">
        <span className="text-[13px] text-[var(--text-muted)]">В этой коробке</span>
        <b className="block font-display text-[22px]" aria-live="polite">
          Насчитано {units(total)}
        </b>
        <p className="mt-1 text-[13px] leading-snug text-[var(--text-muted)]">Выберите, сколько штук перед вами. Если товара нет в коробке, оставьте строку пустой или отметьте ноль.</p>
      </div>
      <Input value={text} onChange={(e) => setText(e.target.value)} placeholder="Найти товар в коробке" aria-label="Найти товар в коробке" type="search" className="text-[16px]" icon={<Search className="h-4 w-4" />} />
      <ul className="mt-3 grid gap-2.5 xl:grid-cols-2">
        {shown.map((l) => (
          <CountRow key={l.goods} line={l} counted={valueOf(l)} onCount={(n) => write(l, recounted(valueOf(l), n, l.goods.startsWith(UNKNOWN) ? l.title : ""))} onChange={(next) => write(l, next)} onClear={() => clear(l)} />
        ))}
      </ul>
      {shown.length === 0 && <p className="py-4 text-center text-[14px] text-[var(--text-muted)]">Товар не найден</p>}
      <Button variant="outline" size="lg" className="mt-3 w-full sm:w-auto" icon={<Plus className="h-4 w-4" />} onClick={() => setAdding(true)}>
        {shown.length === 0 ? "Поискать в магазине" : "Товара нет в списке"}
      </Button>
      <p className="mt-3 text-[13px] leading-snug text-[var(--text-muted)]">Неотмеченные товары продолжат ожидаться. Пересчёт сохраняется автоматически.</p>
      <ActionBar
        action="Сравнить с заказом"
        note={values.length > 0 ? `Насчитано ${units(total)} · отмечено ${positions(values.length)}` : "Укажите количество хотя бы у одного товара"}
        loading={going}
        disabled={values.length === 0}
        onAction={() => void compare()}
      />
      {adding && <AddGoodsSheet start={shown.length === 0 ? text : ""} onAdd={add} onClose={() => setAdding(false)} />}
    </>
  );
}

function Menu({ box }: { box: SupplyBoxHead }) {
  const desk = useDesk();
  const confirm = useConfirm();
  const [, setStage] = useStage();
  const drop = async () => {
    const ok = await confirm({ title: `Закрыть коробку №${box.no} без прихода?`, message: "Пересчёт этой коробки сотрётся, остатки не изменятся.", confirmLabel: "Закрыть коробку", danger: true });
    if (!ok) return;
    const done = await desk.act("void", { box: box.id }, (head) => suppliesApi.dropBox(desk.view.id, box.id, "Открыли по ошибке", head));
    if (done) setStage("order");
  };
  return <ActionMenu title={`Коробка №${box.no}`} label="Действия с коробкой" trigger="header" items={[{ key: "void", label: "Закрыть без прихода", icon: <PackageX className="h-4 w-4" />, danger: true, onSelect: () => void drop() }]} />;
}
