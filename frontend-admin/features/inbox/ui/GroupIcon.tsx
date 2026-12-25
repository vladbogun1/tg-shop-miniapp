import { createElement, type CSSProperties } from "react";
import type { InboxType } from "../model/types";
import { groupIcon } from "./group-style";

/**
 * The icon of an inbox group. The icon component comes from a table (`groupIcon`), so it is drawn with createElement:
 * `const Icon = groupIcon(x); <Icon/>` in a render body reads to React Compiler as a component created during render.
 */
export function GroupIcon({ type, className, style }: { type: InboxType; className?: string; style?: CSSProperties }) {
  return createElement(groupIcon(type), { className, style });
}
