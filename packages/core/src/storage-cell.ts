/**
 * Ячейка поверх `SafeStorage`: значение по ключу + подписка на запись из ЭТОЙ вкладки.
 *
 * Нужна `useSyncExternalStore`, чтобы читать localStorage без «useEffect(() => setX(readStorage()), [])»
 * (правило react-hooks/set-state-in-effect). Снимок — всегда сырая строка (примитив): разбор делает потребитель
 * в `useMemo`, иначе новый объект на каждый вызов `read()` зациклит рендер.
 *
 * Осознанно НЕТ подписки на событие `storage` (другие вкладки): до этой правки админка и Mini App читали значение
 * один раз при монтировании, и синхронизация вкладок была бы новым поведением. Пока есть подписчики (экран смонтирован),
 * значение запоминается, чтобы запись из другой вкладки не меняла его при очередной перерисовке (иначе, например,
 * смена языка в соседней вкладке перемонтировала бы оформление и стёрла ввод); без подписчиков читается заново.
 *
 * Если запись не удалась (приватный режим, квота), значение живёт в памяти ячейки до перезагрузки:
 * переключатели не «залипают», как и раньше, когда состояние держал React.
 */
import type { SafeStorage } from "./storage";

export interface StorageCell {
  /** Сырая строка или `null` (ключа нет / хранилище недоступно). Стабильна между записями. */
  read(): string | null;
  /** `null` — удалить ключ. */
  write(value: string | null): void;
  subscribe(listener: () => void): () => void;
}

const cells = new WeakMap<SafeStorage, Map<string, StorageCell>>();

export function storageCell(store: SafeStorage, key: string): StorageCell {
  let byKey = cells.get(store);
  if (!byKey) cells.set(store, (byKey = new Map()));
  const known = byKey.get(key);
  if (known) return known;

  const listeners = new Set<() => void>();
  /** Значение, которое не удалось записать: перекрывает хранилище, пока оно недоступно. */
  let memory: { value: string | null } | null = null;
  /** Снимок на время жизни подписчиков. */
  let held: { value: string | null } | null = null;
  const cell: StorageCell = {
    read() {
      if (held) return held.value;
      const value = memory ? memory.value : store.getItem(key);
      if (listeners.size > 0) held = { value };
      return value;
    },
    write(value) {
      held = null;
      if (value === null) {
        store.removeItem(key);
        memory = store.getItem(key) === null ? null : { value: null };
      } else {
        memory = store.setItem(key, value) ? null : { value };
      }
      for (const l of [...listeners]) l();
    },
    subscribe(listener) {
      listeners.add(listener);
      return () => {
        listeners.delete(listener);
        if (listeners.size === 0) held = null;
      };
    },
  };
  byKey.set(key, cell);
  return cell;
}
