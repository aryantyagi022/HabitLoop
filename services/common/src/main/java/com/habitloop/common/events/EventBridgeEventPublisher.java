package com.habitloop.common.events;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.services.eventbridge.EventBridgeClient;
import software.amazon.awssdk.services.eventbridge.model.PutEventsRequestEntry;
import software.amazon.awssdk.services.eventbridge.model.PutEventsResponse;

import java.util.UUID;

/** Publishes events to a custom EventBridge bus (LocalStack locally, AWS in the cloud). */
public class EventBridgeEventPublisher implements EventPublisher {
    private static final Logger log = LoggerFactory.getLogger(EventBridgeEventPublisher.class);

    private final EventBridgeClient client;
    private final ObjectMapper mapper;
    private final String busName;
    private final String source;
    private final MeterRegistry registry;

    public EventBridgeEventPublisher(EventBridgeClient client, ObjectMapper mapper, String busName, String source,
                                     MeterRegistry registry) {
        this.client = client;
        this.mapper = mapper;
        this.busName = busName;
        this.source = source;
        this.registry = registry;
    }

    @Override
    public String publish(String detailType, UUID tenantId, Object data) {
        EventEnvelope<Object> envelope = EventEnvelope.of(detailType, tenantId, data);
        String json;
        try {
            json = mapper.writeValueAsString(envelope);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot serialise event", e);
        }
        PutEventsResponse res = client.putEvents(r -> r.entries(PutEventsRequestEntry.builder()
                    .eventBusName(busName)
                    .source(source)
                    .detailType(detailType)
                    .detail(json)
                    .build()));
            if (res.failedEntryCount() > 0) {
                registry.counter("habitloop.events.publish.failures", "type", detailType).increment();
                throw new IllegalStateException("EventBridge rejected event: " + res.entries().get(0).errorMessage());
            }
            registry.counter("habitloop.events.published", "type", detailType).increment();
            log.info("EVENT_PUBLISHED type={} eventId={} bus={}", detailType, envelope.eventId(), busName);
            return envelope.eventId();
    }
}
