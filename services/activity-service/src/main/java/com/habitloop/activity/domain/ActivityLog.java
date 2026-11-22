package com.habitloop.activity.domain;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "activity_logs")
public class ActivityLog {
    @Id
    private UUID id;
    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;
    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;
    @Column(name = "activity_id", nullable = false, updatable = false)
    private UUID activityId;
    @Column(name = "log_date")
    private LocalDate date;
    @Enumerated(EnumType.STRING)
    private LogStatus status;
    private BigDecimal value;
    private String note;
    @Enumerated(EnumType.STRING)
    private LogSource source;
    @Column(name = "source_event_id")
    private String sourceEventId;
    @Column(name = "hour_of_day")
    private int hourOfDay;
    @Column(name = "logged_at")
    private Instant loggedAt;

    protected ActivityLog() {}

    public ActivityLog(Activity activity, LocalDate date) {
        this.id = UUID.randomUUID();
        this.tenantId = activity.getTenantId();
        this.userId = activity.getUserId();
        this.activityId = activity.getId();
        this.date = date;
    }

    public void record(LogStatus status, BigDecimal value, String note, LogSource source, String sourceEventId,
                       int hourOfDay) {
        this.status = status;
        this.value = value;
        this.note = note;
        this.source = source;
        this.sourceEventId = sourceEventId;
        this.hourOfDay = hourOfDay;
        this.loggedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public UUID getUserId() { return userId; }
    public UUID getActivityId() { return activityId; }
    public LocalDate getDate() { return date; }
    public LogStatus getStatus() { return status; }
    public BigDecimal getValue() { return value; }
    public String getNote() { return note; }
    public LogSource getSource() { return source; }
    public String getSourceEventId() { return sourceEventId; }
    public int getHourOfDay() { return hourOfDay; }
    public Instant getLoggedAt() { return loggedAt; }
}
