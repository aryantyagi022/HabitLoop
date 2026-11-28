package com.habitloop.common.events;

import java.util.UUID;

public interface EventPublisher {
    String publish(String detailType, UUID tenantId, Object data);
}
