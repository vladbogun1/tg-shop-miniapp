package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.ai.domain.SubjectLabels;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Names of the card tasks in «ИИ-задачи → История»: «Поставка №12 · карточка». */
@Component
class SupplyCardLabels implements SubjectLabels {

    private static final Pattern ID = Pattern.compile("s(\\d+)-p[0-9a-f]{8}");

    @Override
    public String subjectType() {
        return SupplyCardWork.SUBJECT;
    }

    @Override
    public Map<String, String> labels(Collection<String> subjectIds) {
        Map<String, String> out = new HashMap<>();
        for (String s : subjectIds) {
            Matcher m = ID.matcher(s);
            if (m.matches()) {
                out.put(s, "Поставка №" + m.group(1) + " · карточка");
            }
        }
        return out;
    }
}
