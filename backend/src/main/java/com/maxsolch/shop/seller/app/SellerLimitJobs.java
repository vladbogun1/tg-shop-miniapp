package com.maxsolch.shop.seller.app;

import com.maxsolch.shop.journal.app.ActivityLog;
import com.maxsolch.shop.notification.app.SellerChannel;
import com.maxsolch.shop.seller.domain.Seller;
import com.maxsolch.shop.settings.app.SettingsService;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import static com.maxsolch.shop.platform.util.Texts.escHtml;

/** Tells the staff's group when a seller comes close to its yearly limit: once at 90 % and once at 100 %. */
@Component
public class SellerLimitJobs {

    /** {@code seller.limitWarned.<year>.<id>} = the percent already told about. */
    private static final String WARNED = "seller.limitWarned.";
    /** {@code seller.limitAsked.<year>.<id>}: told that last year's limit has no successor. */
    private static final String ASKED = "seller.limitAsked.";

    private final SellerPlan plan;
    private final SettingsService settings;
    private final SellerChannel channel;

    SellerLimitJobs(SellerPlan plan, SettingsService settings, SellerChannel channel) {
        this.plan = plan;
        this.settings = settings;
        this.channel = channel;
    }

    @SchedulerLock(name = "SellerLimitJobs.check", lockAtMostFor = "PT10M", lockAtLeastFor = "PT1M")
    @Scheduled(cron = "0 20 * * * *")
    public void check() {
        plan.standings(plan.rule()).forEach(this::check);
    }

    private void check(SellerPlan.Standing s) {
        Long limit = s.year().limitMinor();
        if (limit == null || limit <= 0) {
            askForLimit(s.seller());
            return;
        }
        int percent = percent(limit, s.leftMinor());
        String key = key(WARNED, s.seller());
        int told = settings.system(key).map(Integer::parseInt).orElse(0);
        if (percent == told) {
            return;
        }
        settings.putSystem(key, String.valueOf(percent));
        if (percent < told) {
            return; // the limit was raised or money went back: the next time counts again
        }
        String text = percent >= 100
                ? "лимит года исчерпан: вместе с открытыми заказами " + SellerPlan.uah(limit - s.leftMinor()) + " из " + SellerPlan.uah(limit)
                : "до лимита года осталось " + SellerPlan.uah(s.leftMinor()) + " (открытые заказы учтены)";
        tell(s.seller(), text);
    }

    /** The limit is set anew every year; until then nobody watches the turnover. */
    private void askForLimit(Seller s) {
        String key = key(ASKED, s);
        if (plan.hadLimitLastYear(s.id()) && settings.system(key).isEmpty()) {
            settings.putSystem(key, "1");
            tell(s, "лимит на " + plan.year() + " год не задан, магазин за ним не следит. Введите его в «Лимит и доля»");
        }
    }

    private void tell(Seller s, String text) {
        channel.pingChatTopic("seller limit notice failed", ActivityLog.Entry.bot("ADMIN_SELLER_LIMIT").text("Лимит ФОП"),
                "/settings/sellers", () -> "⚠️ <b>ФОП «" + escHtml(s.name()) + "»</b>: " + text);
    }

    /** Without the dashes: a key longer than 64 characters is not saved, and the notice would come every hour. */
    private String key(String kind, Seller s) {
        return kind + plan.year() + "." + s.id().replace("-", "");
    }

    static int percent(long limit, long left) {
        return left <= 0 ? 100 : left * 10 <= limit ? 90 : 0;
    }
}
