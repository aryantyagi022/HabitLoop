package com.habitloop.activity.events;

import com.fasterxml.jackson.databind.JsonNode;
import com.habitloop.activity.domain.LogStatus;
import com.habitloop.activity.domain.ProcessedEvent;
import com.habitloop.activity.repo.ProcessedEventRepository;
import com.habitloop.activity.service.ActivityService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Handles PartnerEventNormalized events (produced by the event-normalizer Lambda).
 * Idempotent via the processed_events inbox table: the insert and the log write share one DB transaction,
 * so a redelivered SQS message is a no-op.
 */
@Component
public class PartnerIngestHandler {
    private static final Logger log = LoggerFactory.getLogger(PartnerIngestHandler.class);

    private final ProcessedEventRepository processed;
    private final ActivityService activityService;

    public PartnerIngestHandler(ProcessedEventRepository processed, ActivityService activityService) {
        this.processed = processed;
        this.activityService = activityService;
    }

    @Transactional
    public void handle(String detailType, JsonNode detail) {
        if (!"PartnerEventNormalized".equals(detailType)) {
            log.debug("Ignoring {}", detailType);
            return;
        }
        String eventId = detail.path("eventId").asText();
        if (eventId.isBlank()) throw new IllegalArgumentException("eventId missing");
        if (processed.existsById(eventId)) {
            log.info("Duplicate partner event {} ignored", eventId);
            return;
        }
        JsonNode d = detail.path("data");
        UUID tenantId = UUID.fromString(detail.path("tenantId").asText());
        String partnerEventId = d.path("partnerEventId").asText(eventId);
        var result = activityService.logFromPartner(tenantId,
                UUID.fromString(d.path("userId").asText()),
                UUID.fromString(d.path("activityId").asText()),
                LocalDate.parse(d.path("localDate").asText()),
                d.path("localHour").asInt(12),
                LogStatus.valueOf(d.path("status").asText("PARTIAL")),
                d.hasNonNull("value") ? new BigDecimal(d.path("value").asText()) : null,
                partnerEventId);
        processed.save(new ProcessedEvent(eventId));
        log.info("Partner event {} {}", eventId, result.isPresent() ? "applied" : "skipped (activity not found)");
    }
}
