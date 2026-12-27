/**
 * Собирает одиночные вопросы «что про этот id» за один проход рендера в общие запросы по `max` штук.
 * Нет ответа про id — null; запрос не удался — отклоняются все вопросы этой пачки.
 */
export function createBatcher<T>(load: (ids: string[]) => Promise<T[]>, idOf: (v: T) => string, max: number): (id: string) => Promise<T | null> {
  interface Waiter {
    resolve: (v: T | null) => void;
    reject: (e: unknown) => void;
  }
  let queue = new Map<string, Waiter[]>();

  async function send(batch: [string, Waiter[]][]) {
    try {
      const found = new Map((await load(batch.map(([id]) => id))).map((v) => [idOf(v), v]));
      for (const [id, waiters] of batch) waiters.forEach((w) => w.resolve(found.get(id) ?? null));
    } catch (e) {
      for (const [, waiters] of batch) waiters.forEach((w) => w.reject(e));
    }
  }

  function flush() {
    const all = [...queue];
    queue = new Map();
    for (let i = 0; i < all.length; i += max) void send(all.slice(i, i + max));
  }

  return (id) =>
    new Promise((resolve, reject) => {
      if (queue.size === 0) setTimeout(flush, 20);
      queue.set(id, [...(queue.get(id) ?? []), { resolve, reject }]);
    });
}
