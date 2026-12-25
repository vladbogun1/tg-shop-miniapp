"use client";

import dynamic from "next/dynamic";
import { useState } from "react";
import { useCart } from "../store";
import { withChunkStub } from "@shop/ui/chunk-stub";

const Drawer = dynamic(() => withChunkStub(import("../ui/CartDrawer").then((m) => m.CartDrawer)));

/** The drawer's code (and its motion) is fetched when the cart opens for the first time, not with every page. */
export function CartDrawer() {
  const open = useCart((s) => s.drawerOpen);
  const [wanted, setWanted] = useState(false);
  // Защёлка: однажды открытая корзина остаётся смонтированной (анимация закрытия, повторное открытие).
  if (open && !wanted) setWanted(true);
  return wanted ? <Drawer /> : null;
}
