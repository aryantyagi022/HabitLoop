package com.habitloop.challenge.events;

import com.fasterxml.jackson.databind.JsonNode;
import com.habitloop.challenge.domain.Enums.FeedType;
import com.habitloop.challenge.domain.FeedItem;
import com.habitloop.challenge.domain.ProcessedEvent;
import com.habitloop.challenge.repo.ChallengeRepository;
import com.habitloop.challenge.repo.FeedItemRepository;
import com.habitloop.challenge.repo.ParticipantRepository;
import com.habitloop.challenge.repo.ProcessedEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Turns ActivityLogged events for habits linked to a challenge into "check-in" feed items.
 * Idempotent through the processed_events inbox table.
 */
@Component
public class ActivityFeedHandler {
    private static final Logger log = LoggerFactory.getLogger(ActivityFeedHandler.class);

    private final ProcessedEventRepository processed;
    private final ChallengeRepository challenges;
    private final ParticipantRepository participants;
    private final FeedItemRepository feed;

    public ActivityFeedHandler(ProcessedEventRepository processed, ChallengeRepository challenges,
                               ParticipantRepository participants, FeedItemRepository feed) {
        this.processed = processed;
        this.challenges = challenges;
        this.participants = participants;
        this.feed = feed;
    }

    @Transactional
    public void handle(String detailType, JsonNode detail) {
        if (!"ActivityLogged".equals(detailType)) return;
        String eventId = detail.path("eventId").asText();
        if (eventId.isBlank() || processed.existsById(eventId)) return;
        processed.save(new ProcessedEvent(eventId));

        JsonNode d = detail.path("data");
        String status = d.path("status").asText();
        if (!d.hasNonNull("challengeId") || "MISSED".equals(status)) return;
        UUID tenantId = UUID.fromString(detail.path("tenantId").asText());
        UUID challengeId = UUID.fromString(d.path("challengeId").asText());
        UUID userId = UUID.fromString(d.path("userId").asText());
        LocalDate date = LocalDate.parse(d.path("date").asText());

        var challenge = challenges.findByTenantIdAndId(tenantId, challengeId).orElse(null);
        var participant = participants.findByChallengeIdAndUserId(challengeId, userId).orElse(null);
        if (challenge == null || participant == null || !challenge.isActiveOn(date)) {
            log.debug("Check-in {} not applicable to challenge {}", eventId, challengeId);
            return;
        }
        String verb = "DONE".equals(status) ? "completed" : "made progress on";
        String via = "PARTNER".equals(d.path("source").asText()) ? " (synced from device)" : "";
        feed.save(new FeedItem(challengeId, tenantId, userId, participant.getDisplayName(), FeedType.CHECK_IN,
                "%s %s %s%s".formatted(participant.getDisplayName(), verb, d.path("activityName").asText("a habit"), via)));
    }
}
