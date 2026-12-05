package edu.ashoka.library.core;

import edu.ashoka.library.core.HoldQueuePolicy.QueuedHold;
import edu.ashoka.library.core.ListAccessPolicy.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class CoreLogicTest {

    // T7: ISBN validation
    @Test void isbnValidation() {
        assertEquals("9780262046305", IsbnValidator.normalize("978-0-262-04630-5"));
        assertEquals("9780809252022", IsbnValidator.normalize("0809252023"));   // ISBN-10 -> 13
        assertNull(IsbnValidator.normalize("9780262046306"));                    // wrong check digit
        assertNull(IsbnValidator.normalize("978026204630"));                     // 12 digits
        assertEquals("introduction to algorithms|cormen thomas h", IsbnValidator.normalizedKey("Introduction to Algorithms!", "Cormen, Thomas H."));
    }

    // T10: fines at the boundary
    @Test void fines() {
        LocalDateTime due = LocalDateTime.of(2026, 1, 10, 23, 59);
        BigDecimal rate = new BigDecimal("5.00"), cap = new BigDecimal("500.00");
        assertEquals(0, FineCalculator.calculate(due, due, rate, cap).amount().signum());
        assertEquals(new BigDecimal("5.00"), FineCalculator.calculate(due, due.plusDays(1), rate, cap).amount());
        assertEquals(1, FineCalculator.calculate(due, due.plusMinutes(1), rate, cap).daysLate());
        assertEquals(cap, FineCalculator.calculate(due, due.plusDays(1000), rate, cap).amount());
    }

    // T5: worked example of A5 §5.7
    @Test void workedExample() {
        List<QueuedHold> q = new ArrayList<>(List.of(
                new QueuedHold(11, 1, 11, "WAITING", false), new QueuedHold(12, 2, 12, "WAITING", false),
                new QueuedHold(13, 3, 13, "WAITING", false), new QueuedHold(14, 4, 14, "WAITING", false)));
        assertEquals(List.of(1, 2, 3, 4), q.stream().map(h -> HoldQueuePolicy.position(q, h.seqNo())).toList());
        q.set(1, new QueuedHold(12, 2, 12, "CANCELLED", false));                       // Bilal cancels
        assertEquals(2, HoldQueuePolicy.position(q, 13));
        assertEquals(3, HoldQueuePolicy.position(q, 14));
        assertEquals(11, HoldQueuePolicy.nextEligible(q).orElseThrow().holdId());         // C1 returned -> Asha
        q.set(0, new QueuedHold(11, 1, 11, "EXPIRED", false));
        q.set(2, new QueuedHold(13, 3, 13, "WAITING", true));                          // Chitra suspended
        assertEquals(14, HoldQueuePolicy.nextEligible(q).orElseThrow().holdId());         // Dev becomes READY
    }

    // T3: hold limit boundary
    @Test void holdLimit() {
        assertNull(HoldQueuePolicy.placementRejection(0, false, 4));
        assertNotNull(HoldQueuePolicy.placementRejection(0, false, 5));
        assertNotNull(HoldQueuePolicy.placementRejection(1, false, 0));
        assertNotNull(HoldQueuePolicy.placementRejection(0, true, 0));
    }

    // T6: permission matrix
    @ParameterizedTest
    @CsvSource({
            "PRIVATE,OWNER,VIEW,ALLOW", "PRIVATE,OWNER,DELETE,ALLOW", "PRIVATE,,VIEW,NOT_FOUND", "PRIVATE,,EDIT_ENTRIES,NOT_FOUND",
            "SHARED,EDITOR,EDIT_ENTRIES,ALLOW", "SHARED,EDITOR,MANAGE_MEMBERS,FORBIDDEN", "SHARED,VIEWER,EDIT_ENTRIES,FORBIDDEN",
            "SHARED,VIEWER,VIEW,ALLOW", "SHARED,,VIEW,NOT_FOUND", "PUBLIC,,VIEW,ALLOW", "PUBLIC,,EDIT_ENTRIES,FORBIDDEN",
            "PUBLIC,EDITOR,CHANGE_VISIBILITY,FORBIDDEN", "PUBLIC,OWNER,CHANGE_VISIBILITY,ALLOW"})
    void listPermissions(String vis, String role, String action, String expected) {
        assertEquals(Decision.valueOf(expected), ListAccessPolicy.decide(Visibility.valueOf(vis),
                role == null ? null : MemberRole.valueOf(role), Action.valueOf(action)));
    }

    @Test void copyStateMachine() {
        assertTrue(CopyStateMachine.canTransition(CopyStatus.AVAILABLE, CopyStatus.ON_LOAN));
        assertTrue(CopyStateMachine.canTransition(CopyStatus.ON_LOAN, CopyStatus.RESERVED));
        assertFalse(CopyStateMachine.canTransition(CopyStatus.WITHDRAWN, CopyStatus.AVAILABLE));
    }

    // T8: recommendations — co-occurrence neighbour ranked first, already-read books excluded
    @Test void recommendations() {
        Map<Long, List<RecoScorer.Neighbour>> n = Map.of(1L, List.of(new RecoScorer.Neighbour(2, 5, 1), new RecoScorer.Neighbour(3, 1, 1), new RecoScorer.Neighbour(1, 9, 1)));
        Map<Long, RecoScorer.Candidate> info = Map.of(
                2L, new RecoScorer.Candidate(2, Set.of(), 0, 0),
                3L, new RecoScorer.Candidate(3, Set.of(10L), 0, 0),
                4L, new RecoScorer.Candidate(4, Set.of(), 0, 2));
        var out = RecoScorer.score(n, Map.of(1L, "Seed"), info, Set.of(10L), Map.of(10L, "AI"), Set.of(1L), 3);
        assertEquals(2L, out.get(0).bookId());
        assertTrue(out.stream().noneMatch(s -> s.bookId() == 1L));
        assertFalse(out.get(0).reasons().isEmpty());
    }

    @Test void topKUsesMinHeapOrder() {
        Map<Long, Double> m = new HashMap<>();
        for (long i = 1; i <= 100; i++) m.put(i, (double) (i % 17));
        var top = TopK.select(m, 5);
        assertEquals(5, top.size());
        assertEquals(16.0, top.get(0).getValue());
        assertTrue(top.get(0).getValue() >= top.get(4).getValue());
    }

    @Test void streak() {
        LocalDate t = LocalDate.of(2026, 3, 10);
        Map<LocalDate, Integer> d = Map.of(t.minusDays(1), 20, t.minusDays(2), 25, t.minusDays(4), 30);
        assertEquals(2, ReadingStreak.current(d, 20, t));          // today not done yet: streak still alive
        assertEquals(3, ReadingStreak.current(new HashMap<>(Map.of(t, 20, t.minusDays(1), 20, t.minusDays(2), 25)), 20, t));
    }
}
