package com.habitloop.activity.domain;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.*;
import java.util.stream.Collectors;

@Entity
@Table(name = "activities")
public class Activity {
    @Id
    private UUID id;
    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;
    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;
    private String name;
    private String description;
    private String category;
    @Enumerated(EnumType.STRING)
    private Frequency frequency;
    @Column(name = "days_of_week")
    private String daysOfWeek;
    @Column(name = "preferred_time")
    private LocalTime preferredTime;
    @Column(name = "duration_minutes")
    private int durationMinutes;
    @Column(name = "target_value")
    private BigDecimal targetValue;
    @Column(name = "target_unit")
    private String targetUnit;
    private String timezone;
    @Column(name = "challenge_id")
    private UUID challengeId;
    private boolean active = true;
    @Column(name = "created_at")
    private Instant createdAt;
    @Column(name = "updated_at")
    private Instant updatedAt;

    protected Activity() {}

    public Activity(UUID tenantId, UUID userId) {
        this.id = UUID.randomUUID();
        this.tenantId = tenantId;
        this.userId = userId;
        this.createdAt = Instant.now();
        this.updatedAt = createdAt;
    }

    @PreUpdate
    void touch() { this.updatedAt = Instant.now(); }

    /** DAILY = every day; WEEKLY = only the selected days. */
    public Set<DayOfWeek> scheduledDays() {
        if (frequency == Frequency.DAILY || daysOfWeek == null || daysOfWeek.isBlank()) {
            return EnumSet.allOf(DayOfWeek.class);
        }
        return Arrays.stream(daysOfWeek.split(",")).map(String::trim).map(DayOfWeek::valueOf)
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(DayOfWeek.class)));
    }

    public boolean isScheduledOn(LocalDate date) { return scheduledDays().contains(date.getDayOfWeek()); }

    public void setSchedule(Frequency frequency, Collection<DayOfWeek> days, LocalTime preferredTime) {
        this.frequency = frequency;
        Set<DayOfWeek> set = frequency == Frequency.DAILY || days == null || days.isEmpty()
                ? EnumSet.allOf(DayOfWeek.class) : EnumSet.copyOf(days);
        this.daysOfWeek = set.stream().sorted().map(Enum::name).collect(Collectors.joining(","));
        if (preferredTime != null) this.preferredTime = preferredTime;
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public UUID getUserId() { return userId; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    public Frequency getFrequency() { return frequency; }
    public String getDaysOfWeek() { return daysOfWeek; }
    public LocalTime getPreferredTime() { return preferredTime; }
    public int getDurationMinutes() { return durationMinutes; }
    public void setDurationMinutes(int durationMinutes) { this.durationMinutes = durationMinutes; }
    public BigDecimal getTargetValue() { return targetValue; }
    public void setTargetValue(BigDecimal targetValue) { this.targetValue = targetValue; }
    public String getTargetUnit() { return targetUnit; }
    public void setTargetUnit(String targetUnit) { this.targetUnit = targetUnit; }
    public String getTimezone() { return timezone; }
    public void setTimezone(String timezone) { this.timezone = timezone; }
    public UUID getChallengeId() { return challengeId; }
    public void setChallengeId(UUID challengeId) { this.challengeId = challengeId; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
