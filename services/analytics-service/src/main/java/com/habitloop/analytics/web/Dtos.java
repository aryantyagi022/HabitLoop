package com.habitloop.analytics.web;

import com.habitloop.analytics.domain.ActivityStats;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

public final class Dtos {
    private Dtos() {
    }

    public record ActivitySummary(String activityId, String name, String frequency, String daysOfWeek,
                                  String preferredTime, String timezone, String challengeId, boolean active,
                                  int currentStreak, int longestStreak, double completionRate,
                                  String todayStatus, LocalDate lastLogDate, int totalLogs) {
    }

    public record TrendPoint(LocalDate date, int scheduled, int done, int partial, int missed, double completionRate) {
    }

    public record Totals(int activeActivities, int scheduledToday, int doneToday, int bestCurrentStreak,
                         double avgCompletionRate) {
    }

    public record Summary(Totals totals, List<ActivitySummary> activities, List<TrendPoint> trend) {
    }

    public record ActivityDetail(ActivitySummary activity, int scheduledDays, int doneDays, int partialDays,
                                 int missedDays, int[] hourHistogram, Integer bestHour,
                                 Map<String, ActivityStats.WeekdayStat> weekdayStats,
                                 List<ActivityStats.SeriesPoint> series) {
    }

    public record ChallengeProgressEntry(int rank, String userId, String activityId, String activityName,
                                         int doneDays, int currentStreak, int longestStreak,
                                         double completionRate, String lastLogDate) {
    }

    public record CohortInsight(String cohort, int activities, int done, int partial, int missed, double completionRate) {
    }
}
