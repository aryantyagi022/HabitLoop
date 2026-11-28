package com.habitloop.common.events;

import java.time.Instant;
import java.util.UUID;

public record EventEnvelope<T>(String eventId, String eventType, UUID tenantId, Instant occurredAt, T data) {
    public static <T> EventEnvelope<T> of(String type, UUID tenantId, T data) {
        return new EventEnvelope<>(UUID.randomUUID().toString(), type, tenantId, Instant.now(), data);
    }
}
