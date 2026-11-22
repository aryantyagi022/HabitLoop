package com.habitloop.activity.web;

import com.habitloop.activity.domain.*;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

public final class Dtos {
    private Dtos() {}

    public record ActivityRequest(
            @NotBlank @Size(max = 80) String name,
            @Size(max = 500) String description,
            @Size(max = 32) String category,
            @NotNull Frequency frequency,
            List<DayOfWeek> daysOfWeek,
            @NotNull LocalTime preferredTime,
            @Min(1) @Max(600) Integer durationMinutes,
            @PositiveOrZero BigDecimal targetValue,
            @Size(max = 16) String targetUnit,
            String timezone,
            UUID challengeId) {}

    public record ScheduleRequest(@NotNull Frequency frequency, List<DayOfWeek> daysOfWeek,
                                  @NotNull LocalTime preferredTime) {}

    public record LogRequest(LocalDate date, LocalTime time, @NotNull LogStatus status,
                             @PositiveOrZero BigDecimal value, @Size(max = 500) String note) {}

    public record ActivityDto(UUID id, String name, String description, String category, Frequency frequency,
                              List<DayOfWeek> daysOfWeek, LocalTime preferredTime, int durationMinutes,
                              BigDecimal targetValue, String targetUnit, String timezone, UUID challengeId,
                              Instant createdAt, Instant updatedAt) {
        public static ActivityDto of(Activity a) {
            return new ActivityDto(a.getId(), a.getName(), a.getDescription(), a.getCategory(), a.getFrequency(),
                    a.scheduledDays().stream().sorted().toList(), a.getPreferredTime(), a.getDurationMinutes(),
                    a.getTargetValue(), a.getTargetUnit(), a.getTimezone(), a.getChallengeId(),
                    a.getCreatedAt(), a.getUpdatedAt());
        }
    }

    public record LogDto(UUID id, UUID activityId, LocalDate date, LogStatus status, BigDecimal value, String note,
                         LogSource source, int hourOfDay, Instant loggedAt) {
        public static LogDto of(ActivityLog l) {
            return new LogDto(l.getId(), l.getActivityId(), l.getDate(), l.getStatus(), l.getValue(), l.getNote(),
                    l.getSource(), l.getHourOfDay(), l.getLoggedAt());
        }
    }

    /** Dashboard row: activity + whether it is due today and today's log (if any). */
    public record TodayItem(ActivityDto activity, boolean scheduledToday, LogDto todayLog) {}
}
