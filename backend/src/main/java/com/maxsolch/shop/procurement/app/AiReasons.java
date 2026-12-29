package com.maxsolch.shop.procurement.app;

import java.util.Map;

/** Why an AI task of a supply did not start or did not finish, in words for its screen. */
final class AiReasons {

    private static final Map<String, String> TEXTS = Map.ofEntries(
            Map.entry("AI_NOT_CONFIGURED", "ИИ не настроен"),
            Map.entry("AI_DISABLED", "ИИ или эта функция выключены в настройках"),
            Map.entry("AI_DAY_LIMIT", "исчерпан дневной лимит ИИ"),
            Map.entry("AI_MONTH_LIMIT", "исчерпан месячный лимит ИИ"),
            Map.entry("AI_FAILED", "модель не ответила"),
            Map.entry("AI_BUSY", "ИИ занят — попробуйте позже"),
            Map.entry("AI_KEY_REJECTED", "провайдер ИИ отклонил ключ"),
            Map.entry("AI_JOB_CEILING", "задача потратила больше своего потолка"),
            Map.entry("AI_DEADLINE", "задача не уложилась во время"),
            Map.entry("AI_RESTARTED", "сервер перезапускался во время задачи"),
            Map.entry("AI_RETRY_LIMIT", "повтор уже был — следующий может запустить владелец"));

    private AiReasons() {
    }

    static String of(String code) {
        if (code == null) {
            return "ИИ не ответил";
        }
        return TEXTS.getOrDefault(code, "ошибка ИИ (" + code + ")");
    }
}
