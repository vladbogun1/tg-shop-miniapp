package com.maxsolch.shop.procurement.domain.evidence;

import com.maxsolch.shop.procurement.domain.evidence.Question.Answer;
import com.maxsolch.shop.procurement.domain.evidence.Question.Choice;
import com.maxsolch.shop.procurement.domain.evidence.Question.Place;

import java.util.Collection;
import java.util.List;
import java.util.stream.Collectors;

/** The wording of the questions (closed list, concept 4.1). Each says why it is asked; numbers come without a guess. */
final class Questions {

    private static final Choice CANNOT = new Choice(Facts.UNKNOWN, "Не могу определить");

    private Questions() {
    }

    /** Goods typed in by hand are on no picture: nothing there "could not be read". */
    private static boolean typed(List<Place> places) {
        return places.stream().allMatch(p -> p.pageId() == null);
    }

    static Question repeat(Stitch.Seam s) {
        List<Place> places = java.util.stream.Stream.concat(s.above().stream(), s.below().stream()).map(r -> new Place(r.pageId(), r.box())).toList();
        int n = s.above().size();
        return new Question(QuestionCode.Q2, s.key(), Field.REPEAT,
                n == 1 ? "Одинаковая позиция видна внизу одного скрина и вверху следующего." : "Одинаковые позиции (" + n + ") видны внизу одного скрина и вверху следующего.",
                n == 1 ? "Сколько раз эта позиция встречается в заказе?" : "Сколько раз эти позиции встречаются в заказе?", Answer.CHOICE,
                List.of(new Choice("ONE", "Один раз"), new Choice("TWO", "Два раза"), new Choice(Facts.UNKNOWN, "Нужен другой скрин")), places,
                "От ответа зависит, сколько штук и на какую сумму мы закупаем.", s.basis());
    }

    static Question hole(ReconciledPage.Hole h) {
        if (LostGoods.COUNT.equals(h.reason()) || LostGoods.TWICE.equals(h.reason())) {
            return counted(h);
        }
        String why = switch (h.reason() == null ? "" : h.reason()) {
            case "CUT" -> "Позиция обрезана краем скрина и не продолжается на следующем.";
            case "ITEMS_NOT_READ" -> "На скрине видно больше товаров, чем прочитано (" + h.raw() + ").";
            case Reconcile.NOTHING_READ -> "На этом скрине ничего не прочиталось. Перечитайте заказ или добавьте скрин крупнее.";
            case "POSSIBLE_AMOUNT" -> "Здесь есть сумма, которая ни к чему не отнесена.";
            case ShopPage.REASON -> "Это похоже на страницу товара в магазине, а не на заказ.";
            case OrderCurrency.OTHER -> "Здесь сумма в другой валюте, в заказ она не вошла.";
            case "POSSIBLE_QUANTITY", Adverts.LOOSE -> "Здесь может быть количество.";
            case "POSSIBLE_ITEM", Adverts.BELOW -> "Здесь может быть ещё один товар.";
            default -> "Этот участок не удалось прочитать.";
        };
        return new Question(QuestionCode.Q3, h.key(), Field.HOLE, why, "Что находится в этом месте?", Answer.CHOICE,
                List.of(new Choice("SERVICE", "Служебный текст"), new Choice("ITEM", "Ещё товар"), new Choice("AMOUNT", "Скидка или доставка"),
                        new Choice(Facts.UNKNOWN, "Добавить скрин")),
                List.of(new Place(h.pageId(), h.box())), "Пока участок не разобран, заказ может быть неполным.", h.key());
    }

    /** Everything is read, but the numbers of the goods do not agree: lines are added and removed in the list itself. */
    private static Question counted(ReconciledPage.Hole h) {
        boolean count = LostGoods.COUNT.equals(h.reason());
        return new Question(QuestionCode.Q3, h.key(), Field.HOLE, count ? "На скрине указано другое число штук, чем прочитано (" + h.raw() + ")."
                : "Возможно, один товар прочитан дважды: два чтения увидели его по-разному.", count ? "Все ли товары заказа есть в списке?" : "Это разные товары? Лишнюю строку уберите из списка.",
                Answer.CHOICE, List.of(new Choice("SERVICE", count ? "Да, список верный" : "Да, это разные товары"), new Choice(Facts.UNKNOWN, count ? "Нет, добавлю скрин" : "Не могу определить")),
                List.of(new Place(h.pageId(), h.box())), "От этого зависит, сколько штук мы закупаем.", h.key());
    }

    static Question number(Field f, String key, List<Place> places, Proof p, String basis) {
        boolean qty = f == Field.QTY;
        boolean typed = typed(places);
        String why = switch (p.rule()) {
            case "readings-differ" -> "Чтения разошлись: " + p.conflicts().stream().map(v -> qty ? v : money(v)).collect(Collectors.joining(" и ")) + ".";
            case "line-does-not-add" -> "Цена × количество не равно напечатанной сумме строки.";
            case "read-once" -> "Число увидело только одно чтение из двух.";
            default -> (qty ? "Количество " : "Цена ") + (typed ? "ещё не " + (qty ? "вписано." : "вписана.") : qty ? "не прочиталось." : "не прочиталась.");
        };
        return new Question(QuestionCode.Q8, key, f, why, (qty ? "Сколько штук" : "Какая цена одной штуки") + (typed ? "?" : qty ? " указано здесь?" : " указана здесь?"),
                qty ? Answer.COUNT : Answer.MONEY, List.of(CANNOT), places,
                qty ? "Столько штук мы будем ждать от поставщика." : "Из этой цены считается себестоимость.", basis);
    }

    static Question total(String key, List<Place> places, String why, String basis) {
        return new Question(QuestionCode.Q8, key, Field.TOTAL, why, "Какая сумма заказа указана здесь?", Answer.MONEY,
                List.of(new Choice("NONE", "Итога нет ни на одном скрине")), places,
                "Итог проверяет все цены и количества сразу.", basis);
    }

    /** @param seen the signs that were read; more than one — the readers or the lines disagree */
    static Question currency(String key, List<Place> places, Collection<String> seen) {
        String why = typed(places) ? "Валюта ещё не указана." : seen.size() > 1 ? "Знак валюты прочитался по-разному: " + String.join(" и ", seen) + "." : "Знак валюты не прочитался.";
        return new Question(QuestionCode.Q8, key, Field.CURRENCY, why, "В какой валюте этот заказ?", Answer.CHOICE,
                List.of(new Choice("CNY", "¥ юани"), new Choice("USD", "$ доллары"), new Choice("EUR", "€ евро"), new Choice("PLN", "zł злотые"),
                        new Choice("UAH", "₴ гривны")), places, "По валюте берётся курс.", key);
    }

    static Question belongs(ReviewResult.AmountRow a, List<ReviewResult.Line> lines, String basis) {
        boolean charge = a.kind().charges();
        List<Choice> choices = new java.util.ArrayList<>();
        if (charge) {
            choices.add(new Choice(DocumentMoney.DELIVERY, "К доставке, сверх товаров"));
        } else {
            choices.add(new Choice(DocumentMoney.ORDER, "Ко всему заказу"));
            java.util.Set<String> seen = new java.util.HashSet<>();
            for (int i = 0; i < lines.size(); i++) {
                ReviewResult.Line l = lines.get(i);
                boolean fits = l.grossMinor() == null || l.grossMinor() >= a.amountMinor();
                if (!l.skipped() && fits && seen.add(LineParts.whole(l.key()))) {
                    choices.add(new Choice(LineParts.whole(l.key()), (i + 1) + "-й товар: " + label(l)));
                }
            }
        }
        choices.add(new Choice(DocumentMoney.INCLUDED, "Уже включена в цены"));
        return new Question(QuestionCode.Q10, a.key(), Field.BELONGS, "Не видно, учтена ли сумма " + money(String.valueOf(a.amountMinor())) + " в ценах товаров.",
                "К чему относится эта сумма?", Answer.CHOICE, choices, List.of(a.place()), "От этого зависит себестоимость каждой штуки.", basis);
    }

    /** Names alone do not tell the lines apart: shops shorten them to the same words. */
    private static String label(ReviewResult.Line l) {
        String name = l.titleRu() == null ? l.title() : l.titleRu();
        String option = l.variantRu() == null ? l.variant() : l.variantRu();
        return java.util.stream.Stream.of(option, name, l.qty() == null ? null : l.qty() + " шт." + (l.unitMinor() == null ? "" : " по " + money(String.valueOf(l.unitMinor()))))
                .filter(s -> s != null && !s.isBlank()).collect(Collectors.joining(" · "));
    }

    static Question freight() {
        return new Question(QuestionCode.Q11, Facts.SUPPLY, Field.FREIGHT, "По документам не видно, как оплачена доставка до нас.",
                "Как оплачивается доставка до нас?", Answer.CHOICE,
                List.of(new Choice("INCLUDED", "Включена в цену"), new Choice("FREE", "Бесплатно"), new Choice("INVOICED", "Есть отдельный счёт"),
                        new Choice("WAITING", "Ждём счёт"), new Choice("UNKNOWN", "Пока неизвестно")), List.of(),
                "Доставка входит в себестоимость. Счёт можно добавить позже.", Facts.SUPPLY);
    }

    static Question name(ReviewResult.Line l, Field f, String why, String basis) {
        QuestionCode code = f == Field.COLOR ? QuestionCode.Q5 : f == Field.MODEL ? QuestionCode.Q4 : QuestionCode.Q6;
        String prompt = switch (f) {
            case COLOR -> "Какой цвет указан в выбранной позиции?";
            case MODEL -> "Введите код модели с заказа или коробки";
            default -> "Что написано в выбранном исполнении?";
        };
        return new Question(code, l.key(), f, why, prompt, Answer.TEXT, List.of(CANNOT), l.places(), "По этому слову выбирается карточка магазина.", basis);
    }

    static Question product(ReviewResult.Line l, QuestionCode code, String why, String basis) {
        String prompt = code == QuestionCode.Q5 ? "Какой это цвет?" : code == QuestionCode.Q6 ? "Какое это исполнение?" : "Какой это товар магазина?";
        return new Question(code, l.key(), Field.PRODUCT, why, prompt, Answer.PRODUCT, List.of(CANNOT), l.places(),
                "Штуки придут на эту карточку.", basis);
    }

    static Question contradiction(ReviewResult.Line l, Collection<String> differs, String basis) {
        boolean fresh = l.product().fresh();
        String said = String.join(", ", differs) + ".";
        String why = fresh ? said.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + said.substring(1) : "Выбранная карточка и заказ расходятся: " + said;
        return new Question(QuestionCode.Q7, l.key(), Field.PRODUCT_REASON, why,
                !fresh ? "Почему это всё-таки тот же товар?" : l.product().productId() == null ? "Почему нужна ещё одна карточка?" : "Почему это новый вариант той же карточки?", Answer.TEXT, List.of(), l.places(), "Ответ останется в истории поставки.", basis);
    }

    static Question price(ReviewResult.Line l, PriceGuard.Decision d, String basis) {
        String why = d.reasons().contains(PriceGuard.Reason.ABOVE_RETAIL) ? "Закупка выше нашей цены продажи."
                : d.reasons().contains(PriceGuard.Reason.BELOW_TENTH_OF_RETAIL) ? "Закупка меньше десятой части нашей цены продажи."
                : "Закупка в три раза отличается от прошлых.";
        return new Question(QuestionCode.Q9, l.key(), Field.PRICE_REASON, why, "Почему цена такая?", Answer.CHOICE,
                List.of(new Choice("SALE", "Поставщик изменил цену"), new Choice("OTHER_SET", "Другой комплект"),
                        new Choice("OUR_PRICE_OLD", "Наша цена устарела"), CANNOT), l.places(),
                "Если цена прочитана неверно, исправьте её в строке.", basis);
    }

    static Question free(ReviewResult.Line l, String basis) {
        return new Question(QuestionCode.Q12, l.key(), Field.FREE_REASON, "Цена этой позиции — ноль.", "Почему за этот товар не платили?", Answer.CHOICE,
                List.of(new Choice("SAMPLE", "Образец"), new Choice("GIFT", "Подарок"), new Choice("REPLACEMENT", "Замена по претензии"), CANNOT),
                l.places(), "Себестоимость будет нулевой, причина останется в истории.", basis);
    }

    private static String money(String minor) {
        return java.math.BigDecimal.valueOf(Long.parseLong(minor), 2).toPlainString();
    }
}
