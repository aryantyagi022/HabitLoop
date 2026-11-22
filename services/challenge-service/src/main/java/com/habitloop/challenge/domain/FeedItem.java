package com.habitloop.challenge.domain;

import com.habitloop.challenge.domain.Enums.FeedType;
import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "feed_items")
public class FeedItem {
    @Id
    private UUID id;
    @Column(name = "challenge_id", nullable = false)
    private UUID challengeId;
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "user_id")
    private UUID userId;
    @Column(name = "display_name")
    private String displayName;
    @Enumerated(EnumType.STRING)
    private FeedType type;
    private String message;
    @Column(name = "created_at")
    private Instant createdAt;

    protected FeedItem() {}

    public FeedItem(UUID challengeId, UUID tenantId, UUID userId, String displayName, FeedType type, String message) {
        this.id = UUID.randomUUID();
        this.challengeId = challengeId;
        this.tenantId = tenantId;
        this.userId = userId;
        this.displayName = displayName;
        this.type = type;
        this.message = message.length() > 500 ? message.substring(0, 500) : message;
        this.createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getChallengeId() { return challengeId; }
    public UUID getUserId() { return userId; }
    public String getDisplayName() { return displayName; }
    public FeedType getType() { return type; }
    public String getMessage() { return message; }
    public Instant getCreatedAt() { return createdAt; }
}
