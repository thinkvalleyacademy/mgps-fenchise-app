package com.mgps.fee.ledger;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

/**
 * Splits one payment across a student's fee lines. What is already due is settled first,
 * oldest due date first; anything left pays monthly fees ahead, month by month, in the same
 * order. More than the session's remaining fee is refused.
 */
public final class Allocation {

    /** A fee line as the allocation sees it. {@code dueNow} includes any late fee; {@code ahead} is what can still be paid in advance. */
    public record Line(UUID id, LocalDate dueDate, String name, BigDecimal dueNow, BigDecimal ahead) {
    }

    public record Share(UUID lineId, BigDecimal amount) {
    }

    private Allocation() {
    }

    public static List<Share> split(List<Line> lines, BigDecimal amount) {
        if (amount == null || amount.signum() <= 0) throw new IllegalArgumentException("Amount must be more than zero");
        List<Line> ordered = new ArrayList<>(lines);
        ordered.sort(Comparator.comparing(Line::dueDate, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(Line::name, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER)));
        Map<UUID, BigDecimal> taken = new LinkedHashMap<>();
        BigDecimal left = amount;
        for (Line l : ordered) {
            if (left.signum() <= 0) break;
            BigDecimal part = left.min(nz(l.dueNow()));
            if (part.signum() > 0) {
                taken.merge(l.id(), part, BigDecimal::add);
                left = left.subtract(part);
            }
        }
        for (Line l : ordered) {
            if (left.signum() <= 0) break;
            BigDecimal part = left.min(nz(l.ahead()));
            if (part.signum() > 0) {
                taken.merge(l.id(), part, BigDecimal::add);
                left = left.subtract(part);
            }
        }
        if (left.signum() > 0) {
            BigDecimal max = amount.subtract(left);
            throw new IllegalArgumentException("That is more than is left to pay for the session. The most you can pay now is ₹" + max.stripTrailingZeros().toPlainString() + ".");
        }
        return taken.entrySet().stream().map(e -> new Share(e.getKey(), e.getValue())).toList();
    }

    public static BigDecimal maxPayable(List<Line> lines) {
        return lines.stream().map(l -> nz(l.dueNow()).add(nz(l.ahead()))).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static BigDecimal nz(BigDecimal b) {
        return b == null || b.signum() < 0 ? BigDecimal.ZERO : b;
    }
}
