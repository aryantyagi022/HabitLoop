package com.habitloop.recommendation.domain;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "recommendations")
public class Recommendation {
    @Id
    private UUID id;
    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;
    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;
    @Column(name = "activity_id", nullable = false, updatable = false)
    private UUID activityId;
    @Column(name = "activity_name")
    private String activityName;
    @Enumerated(EnumType.STRING)
    private RecommendationType type;
    @Enumerated(EnumType.STRING)
    private RecommendationStatus status;
    private String title;
    private String rationale;
    private double confidence;
    @Column(name = "current_frequency")
    private String currentFrequency;
    @Column(name = "current_days")
    private String currentDays;
    @Column(name = "current_time_of_day")
    private String currentTime;
    @Column(name = "suggested_frequency")
    private String suggestedFrequency;
    @Column(name = "suggested_days")
    private String suggestedDays;
    @Column(name = "suggested_time")
    private String suggestedTime;
    private String evidence;
    @Column(name = "created_at", updatable = false)
    private Instant createdAt;
    @Column(name = "updated_at")
    private Instant updatedAt;
    @Column(name = "decided_at")
    private Instant decidedAt;

    protected Recommendation() {}

    public Recommendation(UUID tenantId, UUID userId, UUID activityId, RecommendationType type, Instant now) {
        this.id = UUID.randomUUID();
        this.tenantId = tenantId;
        this.userId = userId;
        this.activityId = activityId;
        this.type = type;
        this.status = RecommendationStatus.PENDING;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void refresh(String activityName, String title, String rationale, double confidence,
                        String currentFrequency, String currentDays, String currentTime,
                        String suggestedFrequency, String suggestedDays, String suggestedTime,
                        String evidence, Instant now) {
        this.activityName = activityName;
        this.title = title;
        this.rationale = rationale;
        this.confidence = confidence;
        this.currentFrequency = currentFrequency;
        this.currentDays = currentDays;
        this.currentTime = currentTime;
        this.suggestedFrequency = suggestedFrequency;
        this.suggestedDays = suggestedDays;
        this.suggestedTime = suggestedTime;
        this.evidence = evidence;
        this.updatedAt = now;
    }

    public void decide(RecommendationStatus outcome, Instant now) {
        this.status = outcome;
        this.decidedAt = now;
        this.updatedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public UUID getUserId() { return userId; }
    public UUID getActivityId() { return activityId; }
    public String getActivityName() { return activityName; }
    public RecommendationType getType() { return type; }
    public RecommendationStatus getStatus() { return status; }
    public String getTitle() { return title; }
    public String getRationale() { return rationale; }
    public double getConfidence() { return confidence; }
    public String getCurrentFrequency() { return currentFrequency; }
    public String getCurrentDays() { return currentDays; }
    public String getCurrentTime() { return currentTime; }
    public String getSuggestedFrequency() { return suggestedFrequency; }
    public String getSuggestedDays() { return suggestedDays; }
    public String getSuggestedTime() { return suggestedTime; }
    public String getEvidence() { return evidence; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public Instant getDecidedAt() { return decidedAt; }
}
