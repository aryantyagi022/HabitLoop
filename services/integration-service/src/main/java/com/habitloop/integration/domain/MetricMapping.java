package com.habitloop.integration.domain;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.util.UUID;

@Entity
@Table(name = "metric_mappings")
public class MetricMapping {
    @Id
    private UUID id;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "connection_id")
    private Connection connection;
    @Enumerated(EnumType.STRING)
    private Metric metric;
    @Column(name = "activity_id")
    private UUID activityId;
    @Column(name = "activity_name")
    private String activityName;
    @Column(name = "target_value")
    private BigDecimal targetValue;

    protected MetricMapping() {}

    public MetricMapping(Metric metric, UUID activityId, String activityName, BigDecimal targetValue) {
        this.id = UUID.randomUUID();
        this.metric = metric;
        this.activityId = activityId;
        this.activityName = activityName;
        this.targetValue = targetValue;
    }

    void attach(Connection c) { this.connection = c; }

    public UUID getId() { return id; }
    public Metric getMetric() { return metric; }
    public UUID getActivityId() { return activityId; }
    public String getActivityName() { return activityName; }
    public BigDecimal getTargetValue() { return targetValue; }
}
