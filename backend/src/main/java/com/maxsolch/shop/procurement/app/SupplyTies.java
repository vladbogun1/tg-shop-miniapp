package com.maxsolch.shop.procurement.app;

import com.maxsolch.shop.procurement.domain.SupplyLine;
import com.maxsolch.shop.procurement.infra.SupplyLineRepository;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Which other supply a line came from or went to. */
@Component
class SupplyTies {

    /** By the number of the line. */
    record Ties(Map<Long, Long> from, Map<Long, Long> to) {
    }

    private final SupplyLineRepository lines;

    SupplyTies(SupplyLineRepository lines) {
        this.lines = lines;
    }

    Ties of(List<SupplyLine> own) {
        Map<Long, Long> from = new HashMap<>();
        Map<Long, Long> to = new HashMap<>();
        Map<Long, SupplyLine> parents = new HashMap<>();
        lines.findAllById(own.stream().map(SupplyLine::getParentId).filter(Objects::nonNull).toList()).forEach(p -> parents.put(p.getId(), p));
        own.stream().filter(l -> l.getParentId() != null && parents.get(l.getParentId()).getSupplyId() != l.getSupplyId())
                .forEach(l -> from.put(l.getId(), parents.get(l.getParentId()).getSupplyId()));
        Map<Long, SupplyLine> split = new HashMap<>();
        own.stream().filter(l -> l.getState() == SupplyLine.State.SPLIT).forEach(l -> split.put(l.getId(), l));
        lines.findByParentIdIn(split.keySet()).stream()
                .filter(c -> c.getState() != SupplyLine.State.CANCELLED && c.getSupplyId() != split.get(c.getParentId()).getSupplyId())
                .forEach(c -> to.put(c.getParentId(), c.getSupplyId()));
        return new Ties(from, to);
    }
}
