package com.habitloop.analytics.domain;

import java.time.LocalDate;

public record DayRecord(String activityId, LocalDate date, String status, Double value, Integer hour, String source) {
    public boolean done() {
        return "DONE".equals(status);
    }
}
