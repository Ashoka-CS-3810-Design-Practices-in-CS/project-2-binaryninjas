package edu.ashoka.library.core;

import java.time.LocalDate;
import java.util.Map;

/** Daily reading goal streak: consecutive days (ending today, or yesterday if today is not done yet) meeting the goal. */
public final class ReadingStreak {
    private ReadingStreak() {}

    public static int current(Map<LocalDate, Integer> pagesByDay, int goal, LocalDate today) {
        LocalDate d = pagesByDay.getOrDefault(today, 0) >= goal ? today : today.minusDays(1);
        int streak = 0;
        while (pagesByDay.getOrDefault(d, 0) >= goal) { streak++; d = d.minusDays(1); }
        return streak;
    }
}
