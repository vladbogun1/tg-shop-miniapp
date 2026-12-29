import type { AiFeature, AiJob, AiTaskRow, AiTaskTab } from "../api";
import { reviewState, reviewStateLabel, statusTone, type AiTone, type ReviewState } from "./job-state";
import { activeStepText } from "./job-steps";

/** Центр ИИ-задач: вкладки, строки, подписи. Чистая логика, без React. */

export const TASK_TABS: { value: AiTaskTab; label: string }[] = [
  { value: "active", label: "Идут" },
  { value: "review", label: "Проверить" },
  { value: "problems", label: "Проблемы" },
  { value: "history", label: "История" },
];

const FEATURE_LABEL: Record<AiFeature, string> = {
  CARD: "Карточка",
  COMPLETION: "Дозаполнение",
  TRANSLATION: "Перевод",
  SUPPLY_EXTRACT: "Поставка: разбор накладной",
  SUPPLY_MATCH: "Поставка: сопоставление",
  SEARCH_TEST: "Проверка поиска",
};

export function featureLabel(feature: AiFeature): string {
  return FEATURE_LABEL[feature] ?? "Задача ИИ";
}

/** Результат старше двух недель не берём в счётчик «ждёт проверки»: он мог устареть. */
export const STALE_AFTER_DAYS = 14;
const DAY_MS = 86_400_000;

export function isStale(job: Pick<AiJob, "finishedAt" | "createdAt">, nowMs: number): boolean {
  const t = Date.parse(job.finishedAt || job.createdAt);
  return Number.isFinite(t) && nowMs - t > STALE_AFTER_DAYS * DAY_MS;
}

export interface TaskRowView {
  id: number;
  title: string;
  admin: string;
  state: ReviewState;
  stateLabel: string;
  tone: AiTone;
  /** Ждёт проверки дольше двух недель: показываем «может устареть». */
  stale: boolean;
  /** Куда вести: в ревью карточки, если результат ждёт проверки, или в поставку. */
  open: { href: string; label: string } | null;
  /** Сумма в копейках: только у финансиста, у остальных поля нет. */
  costMinor: number | null;
  when: string;
  /** Задача идёт: «шаг «Ищу в интернете»» или «в очереди» вместо времени; иначе null. */
  stepText: string | null;
}

/**
 * Объекты, чьи задачи решаются на своём экране, а не во «Проверить»: чтение скринов и карточки поставки, а в старой
 * истории — черновик и накладная прежнего раздела (OwnScreen.java).
 */
const OWN_SCREEN = new Set(["SUPPLY_V4", "SUPPLY_CARD", "SUPPLY_DRAFT", "SUPPLY_FILES"]);

export function isOwnScreen(job: Pick<AiJob, "subjectType">): boolean {
  return OWN_SCREEN.has(job.subjectType);
}

type Subject = Pick<AiJob, "subjectType" | "subjectId">;

function subjectNumber(job: Subject, type: string, id: RegExp): string | null {
  return job.subjectType === type ? (id.exec(job.subjectId ?? "")?.[1] ?? null) : null;
}

/** Черновик прежнего раздела: d12-read, d12-c-L3 → 12. */
const formerDraftId = (job: Subject) => subjectNumber(job, "SUPPLY_DRAFT", /^d(\d+)-/);

/** Экран поставки, к которой относится задача; старый адрес черновика сам ведёт в перенесённую поставку. */
export function supplyHref(job: Subject): string | null {
  const supply = subjectNumber(job, "SUPPLY_CARD", /^s(\d+)-/);
  if (supply) return `/supplies/${supply}`;
  const draft = formerDraftId(job);
  return draft ? `/preorders/drafts/${draft}` : null;
}

/** Задачи прежнего раздела «Поставки»: сервер их объекты уже не называет. */
function formerDraftLabel(job: Subject): string | null {
  const id = formerDraftId(job);
  return id ? `Черновик поставки №${id}` : null;
}

export function taskTitle(row: Pick<AiTaskRow, "job" | "subjectLabel">): string {
  const label = row.subjectLabel ?? formerDraftLabel(row.job);
  const what = featureLabel(row.job.feature);
  return label ? `${what} · ${label}` : what;
}

/** Ревью есть только у карточки товара с готовым ответом, который ещё не применили и не отклонили. */
export function reviewHref(job: Pick<AiJob, "id" | "feature" | "status" | "outcome" | "subjectType">): string | null {
  return job.feature === "CARD" && !isOwnScreen(job) && reviewState(job) === "review" ? `/cards/ai-review/${job.id}` : null;
}

/** Кнопка в строке: проверка карточки или поставка (удалённого черновика нет — без ссылки). */
function openOf(job: AiJob, state: ReviewState): TaskRowView["open"] {
  const review = reviewHref(job);
  if (review) return { href: review, label: "Открыть проверку" };
  const supply = state === "rejected" ? null : supplyHref(job);
  return supply ? { href: supply, label: "Открыть поставку" } : null;
}

/** Готовый результат задачи поставки проверяют в самой поставке, и о решении она сюда не сообщает. */
const OWN_SCREEN_DONE = "Готово, смотрите в поставке";

export function taskRowView(row: AiTaskRow, nowMs: number): TaskRowView {
  const state = reviewState(row.job);
  const inSupply = state === "review" && isOwnScreen(row.job);
  return {
    id: row.job.id,
    title: taskTitle(row),
    admin: row.adminName,
    state,
    stateLabel: inSupply ? OWN_SCREEN_DONE : reviewStateLabel(state),
    tone: state === "review" && !inSupply ? "accent" : statusTone(row.job.status),
    stale: state === "review" && !inSupply && isStale(row.job, nowMs),
    open: openOf(row.job, state),
    costMinor: row.job.costMinor ?? null,
    when: row.job.finishedAt || row.job.createdAt,
    stepText: activeStepText(row.job),
  };
}

const ERROR_TEXT: Record<string, string> = {
  RESTARTED: "Прервано перезапуском сервера, повторите запуск",
  MODEL_FAILED: "Модель не ответила",
  KEY_REJECTED: "Провайдер отклонил ключ",
};

/** Что случилось, человеческими словами: без кодов и названий провайдера. */
export function problemText(job: Pick<AiJob, "status" | "errorCode">): string {
  if (job.status === "EMPTY") return "ИИ не нашёл данных по товару";
  if (job.status === "BAD_ANSWER") return "Ответ ИИ не удалось разобрать";
  return (job.errorCode && ERROR_TEXT[job.errorCode]) || "Сбой при работе ИИ";
}

/** Пустая вкладка: что сказать (макет 09: «Задач пока нет · Запустите «Заполнить с ИИ» в карточке товара»). */
export const EMPTY_TEXT: Record<AiTaskTab, string> = {
  active: "Задач пока нет",
  review: "Нечего проверять",
  problems: "Проблем за неделю не было",
  history: "Задач ИИ пока не было",
};

/** Подсказка под пустой вкладкой, где задачу можно запустить; у «Проверить» и «Проблем» её нет. */
export const EMPTY_HINT: Partial<Record<AiTaskTab, string>> = {
  active: "Запустите «Заполнить с ИИ» в карточке товара.",
  history: "Запустите «Заполнить с ИИ» в карточке товара.",
};

/** Вкладка при входе (макет 06): «Проверить», если там что-то есть, иначе «Идут». */
export function defaultTab(review: number | undefined): AiTaskTab {
  return review && review > 0 ? "review" : "active";
}

export function tabCount(
  tab: AiTaskTab,
  counts: { active: number; review: number; problems: number } | undefined,
): number | undefined {
  if (!counts || tab === "history") return undefined;
  return counts[tab];
}
