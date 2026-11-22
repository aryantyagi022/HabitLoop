package com.habitloop.analytics.domain;

import java.time.LocalDate;

/** One logged day for an activity (latest status wins). */
public record DayRecord(String activityId, LocalDate date, String status, Double value, Integer hour, String source) {
    public boolean done() {
        return "DONE".equals(status);
    }
}
