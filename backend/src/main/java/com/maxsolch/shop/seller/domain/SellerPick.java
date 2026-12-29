package com.maxsolch.shop.seller.domain;

import org.springframework.lang.Nullable;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/** The rule «по обороту»: keeps the sellers' shares of the year's turnover and never goes over a limit. */
public final class SellerPick {

    private SellerPick() {
    }

    /**
     * @param takenMinor what it sold through the shop this year, the unpaid rest of its open orders included
     * @param leftMinor  what may still be sold through it; null = no limit
     */
    public record Candidate(String id, int share, long takenMinor, @Nullable Long leftMinor) {
    }

    /** The one furthest behind its share, of those this order still fits; empty = it fits nobody. */
    public static Optional<String> of(List<Candidate> candidates, long orderMinor) {
        List<Candidate> fit = candidates.stream()
                .filter(c -> c.share() > 0 && (c.leftMinor() == null || c.leftMinor() >= orderMinor)).toList();
        long shares = fit.stream().mapToLong(Candidate::share).sum();
        long total = fit.stream().mapToLong(Candidate::takenMinor).sum() + orderMinor;
        return fit.stream()
                .max(Comparator.comparingDouble((Candidate c) -> (double) total * c.share() / shares - c.takenMinor())
                        .thenComparing(Candidate::id, Comparator.reverseOrder()))
                .map(Candidate::id);
    }
}
