package com.habitloop.common.events;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.UUID;

/** No-op publisher used when habitloop.events.enabled=false (unit/integration tests). */
public class LoggingEventPublisher implements EventPublisher {
    private static final Logger log = LoggerFactory.getLogger(LoggingEventPublisher.class);

    @Override
    public String publish(String detailType, UUID tenantId, Object data) {
        String id = UUID.randomUUID().toString();
        log.info("EVENT_SKIPPED (events disabled) type={} eventId={}", detailType, id);
        return id;
    }
}
