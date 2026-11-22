package com.habitloop.common.events;

import java.time.Instant;
import java.util.UUID;

/**
 * Standard envelope put in the EventBridge "detail" field.
 * eventId is the idempotency key: consumers record processed ids so retries/duplicates are harmless.
 */
public record EventEnvelope<T>(String eventId, String eventType, UUID tenantId, Instant occurredAt, T data) {
    public static <T> EventEnvelope<T> of(String type, UUID tenantId, T data) {
        return new EventEnvelope<>(UUID.randomUUID().toString(), type, tenantId, Instant.now(), data);
    }
}
