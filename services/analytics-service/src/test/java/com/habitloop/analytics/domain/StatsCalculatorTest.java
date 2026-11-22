package com.habitloop.analytics.domain;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StatsCalculatorTest {
    // 2025-03-10 is a Monday
    private static final LocalDate MON = LocalDate.of(2025, 3, 10);

    private static ActivityMeta daily(LocalDate created) {
        return new ActivityMeta("t", "u", "a", "Run", "DAILY", null, "07:00", "UTC", created, null, true);
    }

    private static DayRecord rec(LocalDate d, String status, Integer hour) {
        return new DayRecord("a", d, status, null, hour, "MANUAL");
    }

    @Test
    void dailyStreakCountsConsecutiveDoneDaysAndTodayPendingDoesNotBreakIt() {
        List<DayRecord> days = new ArrayList<>();
        for (int i = 1; i <= 3; i++) days.add(rec(MON.minusDays(i), "DONE", 7));
        ActivityStats s = StatsCalculator.compute(daily(MON.minusDays(5)), days, MON, 30);
        assertEquals(3, s.currentStreak());
        assertEquals("PENDING", s.todayStatus());
    }

    @Test
    void doneTodayExtendsStreakAndMissedTodayResetsIt() {
        List<DayRecord> days = new ArrayList<>(List.of(rec(MON.minusDays(1), "DONE", 7), rec(MON, "DONE", 8)));
        assertEquals(2, StatsCalculator.compute(daily(MON.minusDays(1)), days, MON, 30).currentStreak());
        days.set(1, rec(MON, "MISSED", null));
        assertEquals(0, StatsCalculator.compute(daily(MON.minusDays(1)), days, MON, 30).currentStreak());
    }

    @Test
    void unscheduledDaysAreSkippedForWeeklyHabits() {
        ActivityMeta mwf = new ActivityMeta("t", "u", "a", "Gym", "WEEKLY", "MONDAY,WEDNESDAY,FRIDAY", "18:00", "UTC",
                MON.minusDays(14), null, true);
        // previous Mon, Wed, Fri done; Tue/Thu/weekend are not scheduled and must not break the streak
        List<DayRecord> days = List.of(rec(MON.minusDays(7), "DONE", 18), rec(MON.minusDays(5), "DONE", 18),
                rec(MON.minusDays(3), "DONE", 19));
        ActivityStats s = StatsCalculator.compute(mwf, days, MON, 30);
        assertEquals(3, s.currentStreak());
        assertEquals(18, s.bestHour());
    }

    @Test
    void gapsAreInferredMissedAndLongestStreakIsKept() {
        LocalDate created = MON.minusDays(9);
        List<DayRecord> days = new ArrayList<>();
        for (int i = 9; i >= 5; i--) days.add(rec(MON.minusDays(i), "DONE", 6)); // 5-day run
        // MON-4 missing (inferred missed), MON-3 partial (breaks)
        days.add(rec(MON.minusDays(3), "PARTIAL", 6));
        days.add(rec(MON.minusDays(2), "DONE", 6));
        days.add(rec(MON.minusDays(1), "DONE", 6));
        ActivityStats s = StatsCalculator.compute(daily(created), days, MON, 30);
        assertEquals(2, s.currentStreak());
        assertEquals(5, s.longestStreak());
        assertEquals(9, s.scheduledDays()); // today excluded because not logged yet
        assertEquals(7, s.doneDays());
        assertEquals(1, s.partialDays());
        assertEquals(1, s.missedDays());
        assertEquals(0.778, s.completionRate());
        assertTrue(s.series().stream().anyMatch(p -> p.date().equals(MON.minusDays(4)) && p.inferred() && p.status().equals("MISSED")));
        assertTrue(s.series().stream().anyMatch(p -> p.date().equals(MON.minusDays(20)) && p.status().equals("NOT_STARTED")));
    }

    @Test
    void weekdayStatsTrackSuccessRatePerDay() {
        List<DayRecord> days = List.of(rec(MON.minusDays(7), "DONE", 7), rec(MON.minusDays(6), "MISSED", null));
        ActivityStats s = StatsCalculator.compute(daily(MON.minusDays(7)), days, MON, 30);
        assertEquals(1, s.weekdayStats().get("MONDAY").done());
        assertEquals(1, s.weekdayStats().get("MONDAY").scheduled()); // today (Mon) not logged, not counted
        assertEquals(0, s.weekdayStats().get("TUESDAY").done());
        assertEquals(1, s.hourHistogram()[7]);
    }
}
