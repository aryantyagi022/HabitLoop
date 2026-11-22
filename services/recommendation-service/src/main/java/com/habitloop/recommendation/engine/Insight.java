package com.habitloop.recommendation.engine;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.Map;
import java.util.Set;

/**
 * Engine input: the analytics view of one activity. Built from analytics-service's
 * /api/analytics/activities/{id} response, so the engine itself has no I/O.
 *
 * @param scheduledDays days the habit was due within the lookback window (today excluded until logged)
 * @param hourHistogram completed logs per hour of day (0..23) in the activity's timezone
 */
public record Insight(String activityId, String name, String frequency, Set<DayOfWeek> days, LocalTime preferredTime,
                      double completionRate, int scheduledDays, int doneDays, int[] hourHistogram,
                      Map<DayOfWeek, DayStat> weekdayStats) {

    public record DayStat(int scheduled, int done) {
        double rate() { return scheduled == 0 ? 0 : (double) done / scheduled; }
    }
}
