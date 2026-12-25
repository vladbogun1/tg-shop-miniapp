"use client";

import dynamic from "next/dynamic";
import { useState } from "react";
import { useClientValue } from "@shop/ui/use-client-value";
import { useCompare } from "../store";
import { withChunkStub } from "@shop/ui/chunk-stub";

const Modal = dynamic(() => withChunkStub(import("../ui/CompareModal").then((m) => m.CompareModal)));

/**
 * Loaded when the comparison opens for the first time — or at once when the page address carries
 * `?compare=…` (the modal itself adds those products and opens).
 */
export function CompareModal() {
  const open = useCompare((s) => s.open);
  // Адрес с ?compare=… читаем после гидрации (на сервере его не видно), защёлка — как у корзины.
  const sharedLink = useClientValue(() => new URL(window.location.href).searchParams.has("compare"), false);
  const [wanted, setWanted] = useState(false);
  if ((open || sharedLink) && !wanted) setWanted(true);
  return wanted ? <Modal /> : null;
}
