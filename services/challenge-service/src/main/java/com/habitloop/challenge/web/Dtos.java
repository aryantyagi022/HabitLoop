package com.habitloop.challenge.web;

import com.habitloop.challenge.domain.*;
import com.habitloop.challenge.domain.Enums.*;
import jakarta.validation.constraints.*;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public final class Dtos {
    private Dtos() {}

    public record ChallengeRequest(
            @NotBlank @Size(max = 120) String name,
            @Size(max = 1000) String description,
            @Size(max = 60) String category,
            @NotNull Visibility visibility,
            @NotNull LocalDate startDate,
            @NotNull LocalDate endDate,
            @Min(1) @Max(7) Integer targetPerWeek) {}

    public record ChallengeDto(UUID id, String name, String description, String category, Visibility visibility,
                               LocalDate startDate, LocalDate endDate, int targetPerWeek, UUID ownerId,
                               long participantCount, boolean joined, ParticipantRole myRole, UUID pendingInviteId,
                               Instant createdAt) {
        public static ChallengeDto of(Challenge c, long count, Participant me, Invite invite) {
            return new ChallengeDto(c.getId(), c.getName(), c.getDescription(), c.getCategory(), c.getVisibility(),
                    c.getStartDate(), c.getEndDate(), c.getTargetPerWeek(), c.getOwnerId(), count, me != null,
                    me == null ? null : me.getRole(), invite == null ? null : invite.getId(), c.getCreatedAt());
        }
    }

    public record InviteRequest(@NotBlank @Email @Size(max = 255) String email) {}

    public record InviteDto(UUID id, UUID challengeId, String challengeName, String email, UUID invitedBy,
                            InviteStatus status, Instant createdAt) {
        public static InviteDto of(Invite i, String challengeName) {
            return new InviteDto(i.getId(), i.getChallengeId(), challengeName, i.getEmail(), i.getInvitedBy(),
                    i.getStatus(), i.getCreatedAt());
        }
    }

    public record ParticipantDto(UUID userId, String displayName, ParticipantRole role, Instant joinedAt) {
        public static ParticipantDto of(Participant p) {
            return new ParticipantDto(p.getUserId(), p.getDisplayName(), p.getRole(), p.getJoinedAt());
        }
    }

    public record FeedItemDto(UUID id, UUID userId, String displayName, FeedType type, String message,
                              Instant createdAt) {
        public static FeedItemDto of(FeedItem f) {
            return new FeedItemDto(f.getId(), f.getUserId(), f.getDisplayName(), f.getType(), f.getMessage(),
                    f.getCreatedAt());
        }
    }
}
