package com.maxsolch.shop.procurement.domain;

import com.maxsolch.shop.procurement.domain.evidence.Facts;
import com.maxsolch.shop.procurement.domain.evidence.Field;
import com.maxsolch.shop.procurement.domain.evidence.ReviewResult.Choice;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Everything a person may change on a supply, one by one: where the value belongs, how it looks and until when it may be
 * changed. A field that is not here cannot be changed.
 */
public enum SupplyEdit {

    TITLE(Target.SUPPLY, Form.TEXT, true),
    ON_HAND(Target.SUPPLY, Form.CHOICE, false, "YES"),
    FREIGHT(Target.SUPPLY, Form.CHOICE, true, "INCLUDED", "FREE", "INVOICED", "WAITING", Facts.UNKNOWN),
    FREIGHT_DUE(Target.SUPPLY, Form.DATE, true),
    /** its target is the currency */
    RATE(Target.SUPPLY, Form.RATE, false),

    /** SKIP — these pictures do not belong here */
    UPLOAD(Target.UPLOAD, Form.CHOICE, false, "SKIP"),

    SUPPLIER(Target.DOCUMENT, Form.ID, false),
    SELLER(Target.DOCUMENT, Form.TEXT, false),
    ORDER_NO(Target.DOCUMENT, Form.TEXT, false),
    ORDERED_ON(Target.DOCUMENT, Form.DATE, false),
    CURRENCY(Target.DOCUMENT, Form.CHOICE, false, "CNY", "USD", "EUR", "PLN", "UAH"),
    TOTAL(Target.DOCUMENT, Form.MONEY, false),

    /** SKIP — not for the shop */
    STATE(Target.LINE, Form.CHOICE, false, "SKIP"),
    /** «as on the picture»: one look of a person at everything the readings agree about */
    NAME(Target.LINE, Form.CHOICE, false, "LOOKED"),
    MODEL(Target.LINE, Form.TEXT, false),
    COLOR(Target.LINE, Form.TEXT, false),
    MARKING(Target.LINE, Form.TEXT, false),
    QTY(Target.LINE, Form.COUNT, false),
    UNIT(Target.LINE, Form.MONEY, false),
    PRODUCT(Target.LINE, Form.PRODUCT, false),
    PRODUCT_REASON(Target.LINE, Form.TEXT, false),
    /** the key of another line of new goods, or OWN */
    CARD(Target.LINE, Form.TEXT, false),
    VARIANT(Target.LINE, Form.TEXT, false),

    /** a card that is not in the shop yet; its target is the key of the card */
    CARD_TITLE(Target.CARD, Form.TEXT, false),
    CARD_CATEGORY(Target.CARD, Form.TEXT, false),
    CARD_BRAND(Target.CARD, Form.TEXT, false),
    CARD_PRICE(Target.CARD, Form.MONEY, false),
    CARD_TEXT(Target.CARD, Form.LONG, false),
    /** a JSON object: the key of the characteristic and its value */
    CARD_SPECS(Target.CARD, Form.SPECS, false),
    /** an address, or the key of a picture a person uploaded, on every line; the first is the cover */
    CARD_PHOTOS(Target.CARD, Form.PHOTOS, false);

    public enum Target { SUPPLY, UPLOAD, DOCUMENT, LINE, CARD }

    private enum Form { TEXT, CHOICE, COUNT, MONEY, DATE, RATE, ID, PRODUCT, LONG, SPECS, PHOTOS }

    private static final Pattern MONEY = Pattern.compile("\\d{1,9}(\\.\\d{1,2})?");
    private static final Pattern COUNT = Pattern.compile("[1-9]\\d{0,3}");
    private static final String OWN_PHOTO = "products/[0-9a-f-]{36}/[A-Za-z0-9._-]{1,255}";
    private static final Pattern PHOTO = Pattern.compile("(https?://|/)\\S{1,1000}|" + OWN_PHOTO);
    private static final int TEXT_MAX = 255;
    private static final int LONG_MAX = 5_000;
    private static final int SPECS_MAX = 20_000;
    private static final int PHOTOS_MAX = 10;

    private final Target target;
    private final Form form;
    private final boolean afterFix;
    private final Set<String> choices;

    SupplyEdit(Target target, Form form, boolean afterFix, String... choices) {
        this.target = target;
        this.form = form;
        this.afterFix = afterFix;
        this.choices = Set.of(choices);
    }

    public Target target() {
        return target;
    }

    /** May still be changed when the order is fixed: it touches neither the goods nor what was paid for them. */
    public boolean afterFix() {
        return afterFix;
    }

    public Field field() {
        return Field.valueOf(name());
    }

    /** The value as it is kept; null — it does not look like one. */
    public String clean(String value) {
        String v = value == null ? "" : value.strip();
        if (v.isEmpty()) {
            return null;
        }
        return switch (form) {
            case TEXT -> v.length() <= TEXT_MAX ? v : null;
            case CHOICE -> choices.contains(v) ? v : null;
            case COUNT -> COUNT.matcher(v).matches() ? v : null;
            case MONEY -> MONEY.matcher(v.replace(',', '.')).matches() ? v.replace(',', '.') : null;
            case DATE -> date(v);
            case RATE -> rate(v.replace(',', '.'));
            case ID -> v.matches("\\d{1,18}") ? v : null;
            case PRODUCT -> product(v);
            case LONG -> v.length() <= LONG_MAX ? v : null;
            case SPECS -> v.length() <= SPECS_MAX && v.startsWith("{") ? v : null;
            case PHOTOS -> photos(v);
        };
    }

    /** The picture lies in our store already: there is nothing to load. */
    public static boolean ownPhoto(String photo) {
        return photo.matches(OWN_PHOTO);
    }

    private static String photos(String v) {
        java.util.List<String> all = v.lines().map(String::strip).filter(x -> !x.isEmpty()).distinct().toList();
        return all.size() <= PHOTOS_MAX && all.stream().allMatch(x -> PHOTO.matcher(x).matches()) ? String.join("\n", all) : null;
    }

    private static String date(String v) {
        try {
            return LocalDate.parse(v).toString();
        } catch (java.time.DateTimeException e) {
            return null;
        }
    }

    private static String rate(String v) {
        if (!v.matches("\\d{1,6}(\\.\\d{1,4})?")) {
            return null;
        }
        return new BigDecimal(v).signum() > 0 ? v : null;
    }

    private static String product(String v) {
        try {
            Choice.parse(v);
            return v;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
