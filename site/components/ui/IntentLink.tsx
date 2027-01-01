"use client";

import Link from "next/link";
import { useState, type ComponentProps } from "react";

/**
 * A link whose page is prefetched only when the visitor reaches for it (hover, focus, touch), not as soon as
 * it is on screen. For menus and other blocks that repeat on every page: with the default prefetch one page
 * view cost ~16 more requests, and on 2027-01-01 a crawler in a real browser turned that into ~43 a second.
 */
export function IntentLink({ onMouseEnter, onTouchStart, onFocus, ...rest }: Omit<ComponentProps<typeof Link>, "prefetch">) {
  const [wanted, setWanted] = useState(false);
  return (
    <Link
      {...rest}
      prefetch={wanted ? null : false}
      onMouseEnter={(e) => {
        setWanted(true);
        onMouseEnter?.(e);
      }}
      onTouchStart={(e) => {
        setWanted(true);
        onTouchStart?.(e);
      }}
      onFocus={(e) => {
        setWanted(true);
        onFocus?.(e);
      }}
    />
  );
}
