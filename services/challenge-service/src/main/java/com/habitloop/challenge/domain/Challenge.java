package com.habitloop.challenge.domain;

import com.habitloop.challenge.domain.Enums.Visibility;
import jakarta.persistence.*;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "challenges")
public class Challenge {
    @Id
    private UUID id;
    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;
    @Column(name = "owner_id", nullable = false, updatable = false)
    private UUID ownerId;
    private String name;
    private String description;
    private String category;
    @Enumerated(EnumType.STRING)
    private Visibility visibility;
    @Column(name = "start_date")
    private LocalDate startDate;
    @Column(name = "end_date")
    private LocalDate endDate;
    @Column(name = "target_per_week")
    private int targetPerWeek;
    @Column(name = "created_at", updatable = false)
    private Instant createdAt;

    protected Challenge() {}

    public Challenge(UUID tenantId, UUID ownerId, String name, String description, String category,
                     Visibility visibility, LocalDate startDate, LocalDate endDate, int targetPerWeek) {
        this.id = UUID.randomUUID();
        this.tenantId = tenantId;
        this.ownerId = ownerId;
        this.name = name;
        this.description = description;
        this.category = category;
        this.visibility = visibility;
        this.startDate = startDate;
        this.endDate = endDate;
        this.targetPerWeek = targetPerWeek;
        this.createdAt = Instant.now();
    }

    public boolean isActiveOn(LocalDate d) { return !d.isBefore(startDate) && !d.isAfter(endDate); }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public UUID getOwnerId() { return ownerId; }
    public String getName() { return name; }
    public String getDescription() { return description; }
    public String getCategory() { return category; }
    public Visibility getVisibility() { return visibility; }
    public LocalDate getStartDate() { return startDate; }
    public LocalDate getEndDate() { return endDate; }
    public int getTargetPerWeek() { return targetPerWeek; }
    public Instant getCreatedAt() { return createdAt; }
}
