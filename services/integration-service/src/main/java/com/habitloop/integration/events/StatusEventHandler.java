package com.habitloop.integration.events;

import com.fasterxml.jackson.databind.JsonNode;
import com.habitloop.integration.domain.EventStatus;
import com.habitloop.integration.repo.PartnerEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Closes the loop on the ingestion pipeline by tracking each partner event's outcome:
 * PartnerEventNormalized / PartnerEventRejected (from the Lambda) and ActivityLogged with source=PARTNER
 * (from activity-service). Transitions are monotonic, so duplicates and out-of-order deliveries are harmless.
 */
@Component
public class StatusEventHandler {
    private static final Logger log = LoggerFactory.getLogger(StatusEventHandler.class);
    private final PartnerEventRepository events;

    public StatusEventHandler(PartnerEventRepository events) {
        this.events = events;
    }

    @Transactional
    public void handle(String detailType, JsonNode detail) {
        JsonNode d = detail.path("data");
        String partnerEventId;
        EventStatus next;
        String reason = null;
        switch (detailType) {
            case "PartnerEventNormalized" -> { partnerEventId = d.path("partnerEventId").asText(); next = EventStatus.NORMALIZED; }
            case "PartnerEventRejected" -> {
                partnerEventId = d.path("partnerEventId").asText();
                next = EventStatus.REJECTED;
                reason = d.path("reason").asText("Rejected by normalizer");
            }
            case "ActivityLogged" -> {
                if (!"PARTNER".equals(d.path("source").asText())) return;
                partnerEventId = d.path("sourceEventId").asText();
                next = EventStatus.APPLIED;
            }
            default -> { return; }
        }
        UUID tenantId;
        UUID id;
        try {
            tenantId = UUID.fromString(detail.path("tenantId").asText());
            id = UUID.fromString(partnerEventId);
        } catch (IllegalArgumentException e) {
            log.warn("Ignoring {} with invalid ids: {}", detailType, e.getMessage());
            return;
        }
        String r = reason;
        events.findByTenantIdAndId(tenantId, id).ifPresentOrElse(
                e -> {
                    if (e.transition(next, r)) log.info("Partner event {} -> {}", id, next);
                    else log.debug("Stale transition {} -> {} ignored", e.getStatus(), next);
                },
                () -> log.warn("Partner event {} not found for tenant {}", id, tenantId));
    }
}
