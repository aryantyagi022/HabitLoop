package com.habitloop.integration.domain;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "partner_events")
public class PartnerEvent {
    @Id
    private UUID id;
    @Column(name = "tenant_id")
    private UUID tenantId;
    @Column(name = "user_id")
    private UUID userId;
    @Column(name = "connection_id")
    private UUID connectionId;
    @Enumerated(EnumType.STRING)
    private Provider provider;
    @Column(name = "idempotency_key")
    private String idempotencyKey;
    @Enumerated(EnumType.STRING)
    private Metric metric;
    @Column(name = "metric_value")
    private BigDecimal value;
    @Column(name = "occurred_at")
    private Instant occurredAt;
    @Column(name = "raw_payload")
    private String rawPayload;
    @Enumerated(EnumType.STRING)
    private EventStatus status;
    private String reason;
    @Column(name = "activity_id")
    private UUID activityId;
    private boolean published;
    @Column(name = "received_at")
    private Instant receivedAt;
    @Column(name = "updated_at")
    private Instant updatedAt;

    protected PartnerEvent() {}

    public PartnerEvent(Connection c, String idempotencyKey, Metric metric, BigDecimal value,
                        Instant occurredAt, String rawPayload) {
        this.id = UUID.randomUUID();
        this.tenantId = c.getTenantId();
        this.userId = c.getUserId();
        this.connectionId = c.getId();
        this.provider = c.getProvider();
        this.idempotencyKey = idempotencyKey;
        this.metric = metric;
        this.value = value;
        this.occurredAt = occurredAt;
        this.rawPayload = rawPayload;
        MetricMapping mapping = c.mappingFor(metric);
        this.activityId = mapping == null ? null : mapping.getActivityId();
        this.status = EventStatus.RECEIVED;
        this.receivedAt = Instant.now();
        this.updatedAt = receivedAt;
    }

    /** Applies a status transition; returns false if it would move the event backwards (stale/out-of-order). */
    public boolean transition(EventStatus next, String reason) {
        if (!status.canMoveTo(next)) return false;
        this.status = next;
        this.reason = reason;
        this.updatedAt = Instant.now();
        return true;
    }

    public void markPublished() { this.published = true; }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public UUID getUserId() { return userId; }
    public UUID getConnectionId() { return connectionId; }
    public Provider getProvider() { return provider; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public Metric getMetric() { return metric; }
    public BigDecimal getValue() { return value; }
    public Instant getOccurredAt() { return occurredAt; }
    public EventStatus getStatus() { return status; }
    public String getReason() { return reason; }
    public UUID getActivityId() { return activityId; }
    public boolean isPublished() { return published; }
    public Instant getReceivedAt() { return receivedAt; }
}
