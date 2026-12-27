import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

vi.mock("react", () => ({ useSyncExternalStore: (_s: unknown, get: () => unknown) => get() }));

const PAGE = "b2";

/** Минимальный браузер: одна регистрация с ждущим воркером заданной сборки. */
async function open(waitingBuild: string, { controller = "b1", installing = false } = {}) {
  const url = (build: string) => `https://a.test/sw.js?v=${build}`;
  const worker = { scriptURL: url(waitingBuild), postMessage: vi.fn() };
  const handlers: Record<string, () => void> = {};
  const reg = { waiting: worker, installing: installing ? { addEventListener: vi.fn() } : null, addEventListener: vi.fn(), update: vi.fn() };
  const reload = vi.fn();
  const doc = { readyState: "complete", visibilityState: "visible", addEventListener: vi.fn() };
  vi.stubGlobal("document", doc);
  vi.stubGlobal("window", {
    matchMedia: () => ({ matches: false }),
    addEventListener: vi.fn(),
    setTimeout: (f: () => void, ms: number) => setTimeout(f, ms),
    location: { reload },
  });
  vi.stubGlobal("navigator", {
    serviceWorker: {
      controller: { scriptURL: url(controller) },
      ready: Promise.resolve(reg),
      register: () => Promise.resolve(reg),
      addEventListener: (type: string, f: () => void) => (handlers[type] = f),
    },
  });
  vi.resetModules();
  const pwa = await import("./pwa");
  pwa.startPwa();
  await vi.advanceTimersByTimeAsync(0);
  return { pwa, worker, reload, controllerChange: () => handlers.controllerchange?.() };
}

describe("обновление админки", () => {
  beforeEach(() => {
    vi.useFakeTimers();
    vi.stubEnv("NODE_ENV", "production");
    vi.stubEnv("NEXT_PUBLIC_APP_BUILD", PAGE);
  });
  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllEnvs();
    vi.unstubAllGlobals();
  });

  it("страница уже новая: воркер включается сам, без плашки и перезагрузки", async () => {
    const { pwa, worker, reload, controllerChange } = await open(PAGE);
    expect(pwa.usePwa().updateReady).toBe(false);
    expect(worker.postMessage).toHaveBeenCalledWith({ type: "SKIP_WAITING" });
    controllerChange();
    expect(reload).not.toHaveBeenCalled();
  });

  it("страница старее воркера: плашка, чужое обновление не перезагружает окно", async () => {
    const { pwa, worker, reload, controllerChange } = await open("b3");
    expect(pwa.usePwa().updateReady).toBe(true);
    expect(worker.postMessage).not.toHaveBeenCalled();
    controllerChange();
    expect(reload).not.toHaveBeenCalled();
  });

  it("ждёт пропущенный старый релиз, а воркер этой страницы ещё ставится: плашки нет", async () => {
    const { pwa, worker } = await open("b1.5", { installing: true });
    expect(pwa.usePwa().updateReady).toBe(false);
    expect(worker.postMessage).not.toHaveBeenCalled();
  });

  it("sw.js на сервере сменился под открытым окном (та же сборка в адресе): плашка", async () => {
    const { pwa, worker } = await open(PAGE, { controller: PAGE });
    expect(pwa.usePwa().updateReady).toBe(true);
    expect(worker.postMessage).not.toHaveBeenCalled();
  });

  it("кнопка: перезагрузка по controllerchange, ровно одна", async () => {
    const { pwa, reload, controllerChange } = await open("b3");
    pwa.applyUpdate();
    expect(reload).not.toHaveBeenCalled();
    controllerChange();
    await vi.advanceTimersByTimeAsync(10_000);
    expect(reload).toHaveBeenCalledTimes(1);
  });

  it("кнопка: воркер не включился (завис запрос) — перезагрузка всё равно", async () => {
    const { pwa, reload } = await open("b3");
    pwa.applyUpdate();
    await vi.advanceTimersByTimeAsync(3000);
    expect(reload).toHaveBeenCalledTimes(1);
  });
});
