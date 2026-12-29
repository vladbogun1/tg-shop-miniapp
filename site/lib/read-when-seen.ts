/** Elements somebody already waits for, and what will be done once they are seen. */
const waiting = new WeakMap<Element, { read: () => Promise<void>; run: Promise<void> }>();

/**
 * Runs `read` once the element is really in front of the reader: in the middle half of the screen of a visible tab.
 * Of the calls made while waiting only the latest `read` runs. Without the element there is nothing to wait for.
 */
export function readWhenSeen(element: Element | null, read: () => Promise<void>): Promise<void> {
  if (!element) return read();
  const same = waiting.get(element);
  if (same) {
    same.read = read;
    return same.run;
  }
  const run = seen(element).then(() => {
    const latest = waiting.get(element)?.read ?? read;
    waiting.delete(element);
    return latest();
  });
  waiting.set(element, { read, run });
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
