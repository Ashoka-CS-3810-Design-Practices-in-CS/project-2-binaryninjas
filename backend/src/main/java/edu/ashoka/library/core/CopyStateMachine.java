package edu.ashoka.library.core;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/** A5 §3.2: copy status transition table. */
public final class CopyStateMachine {
    private static final Map<CopyStatus, Set<CopyStatus>> ALLOWED = new EnumMap<>(CopyStatus.class);
    static {
        ALLOWED.put(CopyStatus.AVAILABLE, EnumSet.of(CopyStatus.ON_LOAN, CopyStatus.RESERVED, CopyStatus.WITHDRAWN));
        ALLOWED.put(CopyStatus.ON_LOAN, EnumSet.of(CopyStatus.AVAILABLE, CopyStatus.RESERVED, CopyStatus.WITHDRAWN));
        ALLOWED.put(CopyStatus.RESERVED, EnumSet.of(CopyStatus.ON_LOAN, CopyStatus.AVAILABLE, CopyStatus.RESERVED, CopyStatus.WITHDRAWN));
        ALLOWED.put(CopyStatus.WITHDRAWN, EnumSet.noneOf(CopyStatus.class));
    }
    private CopyStateMachine() {}

    public static boolean canTransition(CopyStatus from, CopyStatus to) {
        return ALLOWED.get(from).contains(to);
    }

    public static void require(CopyStatus from, CopyStatus to) {
        if (!canTransition(from, to))
            throw new IllegalStateException("Copy cannot move from " + from + " to " + to);
    }
}
