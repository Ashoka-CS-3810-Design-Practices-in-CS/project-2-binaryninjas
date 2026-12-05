package edu.ashoka.library.core;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

/** Fine = finePerDay x whole days late, capped at maxFine. Returning exactly at the due time costs nothing (T10). */
public final class FineCalculator {
    private FineCalculator() {}

    public record Result(long daysLate, BigDecimal amount) {}

    public static Result calculate(LocalDateTime dueAt, LocalDateTime returnedAt, BigDecimal finePerDay, BigDecimal maxFine) {
        if (!returnedAt.isAfter(dueAt)) return new Result(0, BigDecimal.ZERO);
        long minutes = ChronoUnit.MINUTES.between(dueAt, returnedAt);
        long days = (minutes + 1439) / 1440; // any part of a day counts as a day
        BigDecimal amount = finePerDay.multiply(BigDecimal.valueOf(days));
        if (maxFine != null && amount.compareTo(maxFine) > 0) amount = maxFine;
        return new Result(days, amount);
    }
}
