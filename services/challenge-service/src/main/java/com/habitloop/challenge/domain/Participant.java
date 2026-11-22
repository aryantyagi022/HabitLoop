package com.habitloop.challenge.domain;

import com.habitloop.challenge.domain.Enums.ParticipantRole;
import jakarta.persistence.*;

import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "participants")
@IdClass(Participant.Key.class)
public class Participant {
    @Id
    @Column(name = "challenge_id")
    private UUID challengeId;
    @Id
    @Column(name = "user_id")
    private UUID userId;
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "display_name")
    private String displayName;
    @Enumerated(EnumType.STRING)
    private ParticipantRole role;
    @Column(name = "joined_at")
    private Instant joinedAt;

    protected Participant() {}

    public Participant(UUID challengeId, UUID userId, UUID tenantId, String displayName, ParticipantRole role) {
        this.challengeId = challengeId;
        this.userId = userId;
        this.tenantId = tenantId;
        this.displayName = displayName;
        this.role = role;
        this.joinedAt = Instant.now();
    }

    public UUID getChallengeId() { return challengeId; }
    public UUID getUserId() { return userId; }
    public UUID getTenantId() { return tenantId; }
    public String getDisplayName() { return displayName; }
    public ParticipantRole getRole() { return role; }
    public Instant getJoinedAt() { return joinedAt; }

    public static class Key implements Serializable {
        private UUID challengeId;
        private UUID userId;

        public Key() {}

        public Key(UUID challengeId, UUID userId) {
            this.challengeId = challengeId;
            this.userId = userId;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Key k && Objects.equals(challengeId, k.challengeId) && Objects.equals(userId, k.userId);
        }

        @Override
        public int hashCode() { return Objects.hash(challengeId, userId); }
    }
}
