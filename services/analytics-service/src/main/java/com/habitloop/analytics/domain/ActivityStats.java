package com.habitloop.analytics.domain;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

public record ActivityStats(
        int currentStreak,
        int longestStreak,
        double completionRate,
        int scheduledDays,
        int doneDays,
        int partialDays,
        int missedDays,
        int totalLogs,
        String todayStatus,
        LocalDate lastLogDate,
        int[] hourHistogram,
        Integer bestHour,
        Map<String, WeekdayStat> weekdayStats,
        List<SeriesPoint> series) {

    public record WeekdayStat(int scheduled, int done) {
        public double rate() {
            return scheduled == 0 ? 0 : (double) done / scheduled;
        }
    }

    /** status: DONE | PARTIAL | MISSED | PENDING | NOT_SCHEDULED | NOT_STARTED; inferred=true when no log existed. */
    public record SeriesPoint(LocalDate date, String status, boolean inferred, Double value, Integer hour) {
    }
}
