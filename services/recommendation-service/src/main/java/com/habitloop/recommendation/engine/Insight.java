package com.habitloop.recommendation.engine;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.Map;
import java.util.Set;

public record Insight(String activityId, String name, String frequency, Set<DayOfWeek> days, LocalTime preferredTime,
                      double completionRate, int scheduledDays, int doneDays, int[] hourHistogram,
                      Map<DayOfWeek, DayStat> weekdayStats) {

    public record DayStat(int scheduled, int done) {
        double rate() { return scheduled == 0 ? 0 : (double) done / scheduled; }
    }
}
