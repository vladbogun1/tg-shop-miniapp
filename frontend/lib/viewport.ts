"use client";

/**
 * On-screen-keyboard detection.
 *
 * A phone keyboard does not resize the layout viewport on iOS (and on Android only sometimes), so
 * a bottom-docked tab bar keeps sitting on top of the field the customer is typing into. The
 * visual viewport DOES shrink, and the difference between the two is what the keyboard occupies.
 *
 * Used to pull the tab bar (and anything else docked to the bottom) out of the way while the
 * keyboard is up — see TabBar and `--tabbar-h`.
 */
import { useEffect, useState } from "react";

/** Below this the shrink is browser chrome (URL bar) rather than a keyboard. */
const KEYBOARD_MIN_PX = 140;

/** Is the keyboard up, judging by the visible height against the tallest one seen at this screen width? */
export function keyboardTakes(tallest: number, visible: number, typing: boolean): boolean {
  return typing && tallest - visible > KEYBOARD_MIN_PX;
}

function isTyping(): boolean {
  const el = document.activeElement;
  return el instanceof HTMLTextAreaElement || (el instanceof HTMLInputElement && !/^(checkbox|radio|range|file|button|submit)$/.test(el.type));
}

/**
 * Same question for the tab bar, which must stay away the whole time. {@link useKeyboardOpen} misses two cases:
 * Android web views shrink the window itself (no difference between the viewports), and iOS shifts the visual
 * viewport down at the end of a page (`offsetTop` eats the difference).
 */
export function useTypingOnKeyboard(): boolean {
  const [open, setOpen] = useState(false);

  useEffect(() => {
    const vv = window.visualViewport;
    if (!vv) return;
    let width = 0;
    let tallest = 0;
    const update = () => {
      if (window.innerWidth !== width) {
        // rotated: the old height says nothing about this orientation
        width = window.innerWidth;
        tallest = 0;
      }
      // `scale`: a zoomed page also shows less, that is not a keyboard
      const visible = vv.height * vv.scale;
      tallest = Math.max(tallest, window.innerHeight, visible);
      setOpen(keyboardTakes(tallest, visible, isTyping()));
    };

    update();
    vv.addEventListener("resize", update);
    document.addEventListener("focusin", update);
    document.addEventListener("focusout", update);
    return () => {
      vv.removeEventListener("resize", update);
      document.removeEventListener("focusin", update);
      document.removeEventListener("focusout", update);
    };
  }, []);

  return open;
}

export function useKeyboardOpen(): boolean {
  const [open, setOpen] = useState(false);

  useEffect(() => {
    const vv = typeof window !== "undefined" ? window.visualViewport : undefined;
    if (!vv) return;

    const update = () => {
      // `offsetTop` matters when the page is scrolled under a pinned keyboard on iOS.
      const hidden = window.innerHeight - vv.height - vv.offsetTop;
      setOpen(hidden > KEYBOARD_MIN_PX);
    };

    update();
    vv.addEventListener("resize", update);
    vv.addEventListener("scroll", update);
    return () => {
      vv.removeEventListener("resize", update);
      vv.removeEventListener("scroll", update);
    };
  }, []);

  return open;
}
