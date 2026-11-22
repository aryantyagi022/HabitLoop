package com.habitloop.challenge.domain;

import com.habitloop.challenge.domain.Enums.InviteStatus;
import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "invites")
public class Invite {
    @Id
    private UUID id;
    @Column(name = "challenge_id", nullable = false)
    private UUID challengeId;
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    private String email;
    @Column(name = "invited_by")
    private UUID invitedBy;
    @Enumerated(EnumType.STRING)
    private InviteStatus status;
    @Column(name = "created_at")
    private Instant createdAt;

    protected Invite() {}

    public Invite(UUID challengeId, UUID tenantId, String email, UUID invitedBy) {
        this.id = UUID.randomUUID();
        this.challengeId = challengeId;
        this.tenantId = tenantId;
        this.email = email.toLowerCase();
        this.invitedBy = invitedBy;
        this.status = InviteStatus.PENDING;
        this.createdAt = Instant.now();
    }

    public void setStatus(InviteStatus status) { this.status = status; }

    public UUID getId() { return id; }
    public UUID getChallengeId() { return challengeId; }
    public UUID getTenantId() { return tenantId; }
    public String getEmail() { return email; }
    public UUID getInvitedBy() { return invitedBy; }
    public InviteStatus getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
}
