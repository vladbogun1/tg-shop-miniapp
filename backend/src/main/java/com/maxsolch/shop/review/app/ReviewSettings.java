package com.maxsolch.shop.review.app;

import com.maxsolch.shop.settings.app.SettingsContribution;
import com.maxsolch.shop.settings.domain.SettingDefinition;
import com.maxsolch.shop.settings.domain.SettingGroup;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;

import static com.maxsolch.shop.settings.domain.SettingDefinition.boolSetting;
import static com.maxsolch.shop.settings.domain.SettingDefinition.intSetting;
import static com.maxsolch.shop.settings.domain.SettingDefinition.selectSetting;
import static com.maxsolch.shop.settings.domain.SettingDefinition.textSetting;

/**
 * Product reviews and the review bonus.
 *
 * <p>The keys are the contract with the stored rows and the admin page: they never change. {@code @Order} fixes the
 * place of the group on the settings page.
 */
@Component
@Order(50)
public class ReviewSettings implements SettingsContribution {

    // Product reviews and the review bonus (V44, ReviewService / ReviewReminderJob).
    public static final String REVIEWS_ENABLED = "reviews.enabled";
    public static final String REVIEWS_PREMODERATION = "reviews.premoderation";
    public static final String REVIEWS_BONUS_PERCENT = "reviews.bonusPercent";
    /** Ceiling of the review bonus in ₴ (V63, promo_codes.max_discount_minor); 0 = no ceiling. */
    public static final String REVIEWS_BONUS_MAX_UAH = "reviews.bonusMaxDiscountUah";
    /** The bonus of a review without photos; the two keys above are the bonus of one with a photo (V106). */
    public static final String REVIEWS_BONUS_NO_PHOTO_PERCENT = "reviews.bonusNoPhotoPercent";
    public static final String REVIEWS_BONUS_NO_PHOTO_MAX_UAH = "reviews.bonusNoPhotoMaxDiscountUah";
    /** Each further product of the order reviewed with a photo raises the ceiling by this, up to the next key. */
    public static final String REVIEWS_BONUS_NEXT_PHOTO_UAH = "reviews.bonusNextPhotoUah";
    public static final String REVIEWS_BONUS_TOP_UAH = "reviews.bonusTopDiscountUah";
    public static final String REVIEWS_BONUS_VALID_DAYS = "reviews.bonusValidDays";
    public static final String REVIEWS_MIN_LENGTH = "reviews.minLength";
    public static final String REVIEWS_REMINDER_DAYS = "reviews.reminderDays";
    public static final String REVIEWS_BONUS_EXPIRY_REMINDER_DAYS = "reviews.bonusExpiryReminderDays";
    public static final String REVIEWS_MAX_PER_DAY = "reviews.maxPerDay";

    @Override
    public List<SettingGroup> groups() {
        return List.of(
                new SettingGroup("reviews", "Отзывы",
                    "Отзывы покупателей о товарах из доставленных заказов и бонусный промокод за отзыв."));
    }

    @Override
    public List<SettingDefinition> definitions() {
        return List.of(
            boolSetting(REVIEWS_ENABLED, "reviews",
                    "Отзывы включены",
                    "Покупатели могут оставлять отзывы о товарах из доставленных заказов, а на карточке "
                            + "товара видны оценка и отзывы. Выключите — форма и напоминания пропадут.",
                    true),
            boolSetting(REVIEWS_PREMODERATION, "reviews",
                    "Премодерация",
                    "Отзыв появляется на сайте только после того, как его опубликует админ (раздел «Отзывы»). "
                            + "Выключите — отзыв публикуется сразу. "
                            + "Фото публикуются вместе с отзывом; пока премодерация включена, добавить фото к уже "
                            + "опубликованному отзыву нельзя.",
                    true),
            intSetting(REVIEWS_BONUS_PERCENT, "reviews",
                    "Бонус за отзыв с фото",
                    "Скидка личного одноразового промокода за отзыв, к которому покупатель приложил фото товара. "
                            + "Один промокод на заказ. Если сначала был отзыв без фото, промокод вырастет до этого "
                            + "размера, когда фото добавят, — пока он не использован. 0 — за фото не доплачиваем: "
                            + "отзыв с фото даёт столько же, сколько без фото.",
                    5, 0, 50, "%"),
            intSetting(REVIEWS_BONUS_MAX_UAH, "reviews",
                    "Бонус за отзыв с фото — не больше",
                    "Потолок скидки по бонусному промокоду в гривнах: 5 % от заказа на 10 000 ₴ при потолке "
                            + "100 ₴ дадут −100 ₴, а не −500 ₴. Действует на новые коды; покупатель видит "
                            + "«−5 % (до 100 ₴)». 0 — без потолка.",
                    100, 0, 100000, "₴"),
            intSetting(REVIEWS_BONUS_NEXT_PHOTO_UAH, "reviews",
                    "За каждый следующий товар с фото — ещё",
                    "В заказе несколько товаров: на столько гривен растёт потолок того же промокода за второй, третий "
                            + "и следующий отзыв с фото, пока промокод не использован. 0 — не растёт.",
                    50, 0, 100000, "₴"),
            intSetting(REVIEWS_BONUS_TOP_UAH, "reviews",
                    "Бонус за весь заказ — не больше",
                    "До какого потолка промокод может вырасти, когда покупатель отзывается о нескольких товарах заказа. "
                            + "Меньше потолка за один отзыв с фото — не растёт.",
                    200, 0, 100000, "₴"),
            intSetting(REVIEWS_BONUS_NO_PHOTO_PERCENT, "reviews",
                    "Бонус за отзыв без фото",
                    "Скидка личного промокода за первый опубликованный отзыв по заказу, если фото нет. "
                            + "0 — без бонуса: промокод дают только за отзыв с фото.",
                    2, 0, 50, "%"),
            intSetting(REVIEWS_BONUS_NO_PHOTO_MAX_UAH, "reviews",
                    "Бонус за отзыв без фото — не больше",
                    "Потолок скидки по этому промокоду в гривнах. 0 — без потолка.",
                    40, 0, 100000, "₴"),
            intSetting(REVIEWS_BONUS_VALID_DAYS, "reviews",
                    "Срок действия бонуса",
                    "Сколько дней действует бонусный промокод с момента выдачи.",
                    60, 1, 365, "дн."),
            intSetting(REVIEWS_BONUS_EXPIRY_REMINDER_DAYS, "reviews",
                    "Напомнить, что бонус сгорает, за",
                    "За сколько дней до конца срока бот напомнит о неиспользованном бонусном промокоде "
                            + "(один раз на код). 0 — не напоминать.",
                    3, 0, 30, "дн."),
            intSetting(REVIEWS_MIN_LENGTH, "reviews",
                    "Минимальная длина отзыва",
                    "Короче — покупатель увидит просьбу написать подробнее.",
                    10, 1, 1000, "симв."),
            intSetting(REVIEWS_REMINDER_DAYS, "reviews",
                    "Напомнить об отзыве через",
                    "Через сколько дней после доставки бот напомнит оставить отзыв (один раз на заказ). "
                            + "0 — не напоминать.",
                    2, 0, 60, "дн."),
            intSetting(REVIEWS_MAX_PER_DAY, "reviews",
                    "Отзывов в сутки от покупателя",
                    "Защита от спама: сколько отзывов один покупатель может оставить за 24 часа. "
                            + "0 — без ограничения.",
                    10, 0, 100, "шт"));
    }
}
