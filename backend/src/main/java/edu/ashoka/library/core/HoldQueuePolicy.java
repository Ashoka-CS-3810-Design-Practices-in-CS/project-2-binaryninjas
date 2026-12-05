package edu.ashoka.library.core;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * A4 A1 / A5 §5.7: FIFO hold queue rules over plain records.
 * Next eligible = WAITING hold with the smallest seq_no whose account is ACTIVE (suspended users are skipped, N2).
 * Position = number of earlier WAITING holds + 1 (computed, never stored).
 */
public final class HoldQueuePolicy {
    public static final int MAX_ACTIVE_HOLDS = 5;
    public static final int PICKUP_DAYS = 3;

    public record QueuedHold(long holdId, long userId, int seqNo, String status, boolean userSuspended) {}

    private HoldQueuePolicy() {}

    public static Optional<QueuedHold> nextEligible(List<QueuedHold> holds) {
        return holds.stream()
                .filter(h -> "WAITING".equals(h.status()) && !h.userSuspended())
                .min(Comparator.comparingInt(QueuedHold::seqNo));
    }

    public static int position(List<QueuedHold> holds, int seqNo) {
        return (int) holds.stream().filter(h -> "WAITING".equals(h.status()) && h.seqNo() < seqNo).count() + 1;
    }

    public static int queueLength(List<QueuedHold> holds) {
        return (int) holds.stream().filter(h -> "WAITING".equals(h.status())).count();
    }

    /** Returns null when allowed, otherwise the rejection reason (ER4). */
    public static String placementRejection(int availableCopies, boolean alreadyHoldsOrBorrows, int activeHolds) {
        if (availableCopies > 0) return "Copies are available: borrow one at the circulation desk.";
        if (alreadyHoldsOrBorrows) return "You already have an active hold or loan for this edition.";
        if (activeHolds >= MAX_ACTIVE_HOLDS) return "You already have " + MAX_ACTIVE_HOLDS + " active holds, the maximum allowed.";
        return null;
    }
}
