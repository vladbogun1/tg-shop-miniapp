/** Elements somebody already waits for, and what will be done once they are seen. */
const waiting = new WeakMap<Element, Promise<void>>();

/**
 * Runs `read` once the element is really in front of the reader: in the middle half of the screen of a visible tab.
 * Calls made while waiting share one run. Without the element there is nothing to wait for.
 */
export function readWhenSeen(element: Element | null, read: () => Promise<void>): Promise<void> {
  if (!element) return read();
  const same = waiting.get(element);
  if (same) return same;
  const run = seen(element).then(() => {
    waiting.delete(element);
    return read();
  });
  waiting.set(element, run);
  return run;
}

function seen(element: Element): Promise<void> {
  return new Promise((resolve) => {
    let onScreen = false;
    const check = () => {
      if (!onScreen || document.visibilityState !== "visible") return;
      observer.disconnect();
      document.removeEventListener("visibilitychange", check);
      resolve();
    };
    const observer = new IntersectionObserver(
      (entries) => {
        onScreen = entries[entries.length - 1].isIntersecting;
        check();
      },
      { rootMargin: "-25% 0px -25% 0px" },
    );
    observer.observe(element);
    document.addEventListener("visibilitychange", check);
  });
}
