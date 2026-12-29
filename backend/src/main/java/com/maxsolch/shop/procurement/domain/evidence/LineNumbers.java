package com.maxsolch.shop.procurement.domain.evidence;

import com.maxsolch.shop.procurement.domain.evidence.Proof.Status;
import com.maxsolch.shop.procurement.domain.evidence.ReconciledPage.Row;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * How many and for how much, of one line. Three printed numbers that meet to the cent («199 × 2 = 398») prove one
 * another; two readings that agree do not yet, the total of the order may prove them later.
 *
 * @param printed all of it is as printed and undisputed: the line may take part in the check of the total
 */
record LineNumbers(Integer qty, Long unitMinor, Long grossMinor, Proof qtyProof, Proof unitProof, boolean printed) {

    private record Sum(int qty, long unit, long total) {
    }

    static LineNumbers of(Row r, Facts facts) {
        Integer saidQty = Printed.count(facts.get(r.key(), Field.QTY, basis(Field.QTY, r)));
        Long saidUnit = Printed.money(facts.get(r.key(), Field.UNIT, basis(Field.UNIT, r)));
        Set<Integer> qtys = r.qty().values(Printed::count);
        Set<Long> units = r.unit().values(Printed::money);
        Set<Long> totals = r.total().values(Printed::money);
        List<Sum> sums = new ArrayList<>();
        for (int q : saidQty == null ? qtys : Set.of(saidQty)) {
            for (long u : saidUnit == null ? units : Set.of(saidUnit)) {
                totals.stream().filter(t -> InvoiceMoney.lineAdds(u, q, t)).forEach(t -> sums.add(new Sum(q, u, t)));
            }
        }
        if (sums.size() == 1) {
            Sum s = sums.getFirst();
            return new LineNumbers(s.qty, s.unit, s.total, proof(Field.QTY, saidQty, s.qty), proof(Field.UNIT, saidUnit, s.unit), true);
        }
        boolean disagree = !totals.isEmpty() && !units.isEmpty() && !qtys.isEmpty() && saidQty == null && saidUnit == null;
        Proof q = read(Field.QTY, r.qty(), saidQty, qtys, disagree, r);
        Integer qty = saidQty != null ? saidQty : qtys.size() == 1 ? qtys.iterator().next() : null;
        Long unit = saidUnit != null ? saidUnit : units.size() == 1 ? units.iterator().next() : null;
        Long total = saidUnit == null && totals.size() == 1 ? totals.iterator().next() : null;
        if (units.isEmpty() && saidUnit == null && total != null) {
            // only the sum of the line is printed: the price of one is what it gives, a remainder is spread by the lots
            Proof p = read(Field.UNIT, r.total(), null, totals, false, r);
            return new LineNumbers(qty, qty == null ? null : Math.round(total / (double) qty), total, q, p, agreed(q) && agreed(p));
        }
        Proof u = read(Field.UNIT, r.unit(), saidUnit, units, disagree, r);
        Long gross = qty == null || unit == null || disagree ? null : Math.multiplyExact(unit, (long) qty);
        return new LineNumbers(qty, unit, gross, q, u, agreed(q) && agreed(u));
    }

    /** The order itself adds up, so do the numbers of its lines. */
    LineNumbers provenByTotal() {
        return new LineNumbers(qty, unitMinor, grossMinor, lift(qtyProof), lift(unitProof), printed);
    }

    /** The price of one is another sum printed at the line; the total of the order is what proves it. */
    LineNumbers paid(long unit) {
        return new LineNumbers(qty, unit, Math.multiplyExact(unit, (long) qty), qtyProof, Proof.of(Field.UNIT, Status.UNCONFIRMED, unit, "paid-price"), agreed(qtyProof));
    }

    static String basis(Field f, Row r) {
        return Fingerprint.of(f, r.qty(), r.unit(), r.total());
    }

    private static Proof lift(Proof p) {
        return p.status() == Status.UNCONFIRMED ? Proof.of(p.field(), Status.PROVEN, p.value(), "document-total") : p;
    }

    private static boolean agreed(Proof p) {
        return p.status() != Status.QUESTION && p.status() != Status.BLOCKED;
    }

    private static Proof proof(Field f, Object said, Object value) {
        return Proof.of(f, said == null ? Status.PROVEN : Status.MANUAL, value, said == null ? "line-adds" : "typed");
    }

    private static Proof read(Field f, Seen seen, Object said, Set<?> values, boolean disagree, Row r) {
        if (said != null) {
            return Proof.of(f, Status.MANUAL, said, "typed");
        }
        if (values.size() != 1) {
            return new Proof(f, Status.QUESTION, null, values.isEmpty() ? "not-read" : "readings-differ", values.stream().map(String::valueOf).toList());
        }
        Object v = values.iterator().next();
        if (disagree) {
            return Proof.of(f, Status.QUESTION, v, "line-does-not-add");
        }
        if (seen.independent()) {
            return Proof.of(f, Status.PROVEN, v, "own-recognizer");
        }
        // one reader out of two did not see the number: his silence is a doubt
        return seen.twice() || r.one() ? Proof.of(f, Status.UNCONFIRMED, v, "readings-agree") : Proof.of(f, Status.QUESTION, v, "read-once");
    }
}
