package com.habitloop.common.events;

import java.util.UUID;

public interface EventPublisher {
    /** Publishes a domain event; returns the generated eventId. */
    String publish(String detailType, UUID tenantId, Object data);
}
