import { createElement } from "react";
import { sourceIcon } from "./source-icon";

/** The icon of an event source; drawn with createElement for the same reason as inbox/ui/GroupIcon. */
export function SourceIcon({ source, className }: { source: string; className?: string }) {
  return createElement(sourceIcon(source), { className });
}
