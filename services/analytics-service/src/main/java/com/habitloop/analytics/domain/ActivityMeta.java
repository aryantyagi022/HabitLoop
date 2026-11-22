package com.habitloop.analytics.domain;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;

/** Denormalised activity snapshot copied from activity events, so analytics never calls activity-service. */
public record ActivityMeta(String tenantId, String userId, String activityId, String name,
                           String frequency, String daysOfWeek, String preferredTime, String timezone,
                           LocalDate createdDate, String challengeId, boolean active) {

    public Set<DayOfWeek> scheduledDays() {
        if ("DAILY".equals(frequency) || daysOfWeek == null || daysOfWeek.isBlank()) {
            return EnumSet.allOf(DayOfWeek.class);
        }
        Set<DayOfWeek> days = EnumSet.noneOf(DayOfWeek.class);
        Arrays.stream(daysOfWeek.split(",")).map(String::trim).filter(s -> !s.isEmpty())
                .forEach(s -> days.add(DayOfWeek.valueOf(s)));
        return days;
    }

    public boolean isScheduledOn(LocalDate date) {
        return scheduledDays().contains(date.getDayOfWeek());
    }

    public ZoneId zone() {
        try {
            return ZoneId.of(timezone);
        } catch (Exception e) {
            return ZoneId.of("UTC");
        }
    }
}
