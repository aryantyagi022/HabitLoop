package com.habitloop.integration.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.habitloop.common.error.ApiException;
import com.habitloop.common.events.EventPublisher;
import com.habitloop.common.security.AuthUser;
import com.habitloop.integration.domain.*;
import com.habitloop.integration.repo.ConnectionRepository;
import com.habitloop.integration.repo.PartnerEventRepository;
import com.habitloop.integration.web.Dtos.PartnerEventDto;
import com.habitloop.integration.web.Dtos.TestEventRequest;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Ingestion pipeline entry point (step 3 of the end-to-end flow):
 * <ol>
 *   <li>Authenticate the partner (HMAC) or the user (JWT, for the simulator).</li>
 *   <li>Validate the payload <em>shape</em> only; business validation is the normalizer Lambda's job.</li>
 *   <li>Persist the raw event in RDS, de-duplicated by (connection, Idempotency-Key).</li>
 *   <li>Publish PartnerEventReceived to EventBridge. If publishing fails the row stays
 *       {@code published=false} and the outbox relay retries it (at-least-once delivery).</li>
 * </ol>
 */
@Service
public class IngestionService {
    private static final Logger log = LoggerFactory.getLogger(IngestionService.class);

    private final ConnectionRepository connections;
    private final PartnerEventRepository events;
    private final EventPublisher publisher;
    private final WebhookSignatureVerifier verifier;
    private final ConnectionService connectionService;
    private final ObjectMapper mapper;
    private final MeterRegistry registry;

    /** Only rows older than this are relayed, so we never race the inline publish of an in-flight request. */
    @org.springframework.beans.factory.annotation.Value("${habitloop.outbox.min-age-seconds:10}")
    private long relayMinAgeSeconds = 10;

    public IngestionService(ConnectionRepository connections, PartnerEventRepository events, EventPublisher publisher,
                            WebhookSignatureVerifier verifier, ConnectionService connectionService,
                            ObjectMapper mapper, MeterRegistry registry) {
        this.connections = connections;
        this.events = events;
        this.publisher = publisher;
        this.verifier = verifier;
        this.connectionService = connectionService;
        this.mapper = mapper;
        this.registry = registry;
    }

    /** Signed partner webhook. */
    public PartnerEventDto receiveWebhook(String provider, UUID connectionId, byte[] body,
                                          String signature, String idempotencyKey) {
        Connection c = connections.findById(connectionId).orElse(null);
        // Same response for unknown connection and bad signature: do not leak which ids exist.
        if (c == null || !c.getProvider().name().equalsIgnoreCase(provider)
                || !verifier.verify(c.getWebhookSecret(), body, signature)) {
            log.warn("WEBHOOK_SIGNATURE_INVALID provider={} connection={}", provider, connectionId);
            registry.counter("habitloop.webhook.rejected", "reason", "signature").increment();
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Invalid webhook signature");
        }
        if (!c.isActive()) throw new ApiException(HttpStatus.GONE, "Connection is disconnected");

        JsonNode json;
        try {
            json = mapper.readTree(body);
        } catch (Exception e) {
            throw ApiException.badRequest("Body must be JSON");
        }
        if (json == null || !json.isObject()) throw ApiException.badRequest("Body must be a JSON object");
        String key = idempotencyKey != null && !idempotencyKey.isBlank() ? idempotencyKey : json.path("eventId").asText("");
        if (key.isBlank()) throw ApiException.badRequest("Idempotency-Key header (or eventId) is required");
        if (key.length() > 128) throw ApiException.badRequest("Idempotency-Key too long");
        if (json.hasNonNull("externalUserId") && !c.getExternalUserId().equals(json.get("externalUserId").asText()))
            throw ApiException.badRequest("externalUserId does not match connection");

        Metric metric = parseMetric(json.path("metric").asText(""));
        if (!json.path("value").isNumber()) throw ApiException.badRequest("value must be a number");
        BigDecimal value = json.get("value").decimalValue();
        Instant occurredAt = parseInstant(json.path("occurredAt").asText(""));
        return ingest(c, key, metric, value, occurredAt, new String(body, StandardCharsets.UTF_8));
    }

    /** "Simulate device event" button in the UI: same pipeline as a real webhook, authenticated by JWT. */
    public PartnerEventDto simulate(AuthUser user, UUID connectionId, TestEventRequest req) {
        Connection c = connectionService.owned(user, connectionId);
        if (!c.isActive()) throw new ApiException(HttpStatus.GONE, "Connection is disconnected");
        Instant at = req.occurredAt() != null ? req.occurredAt() : Instant.now();
        Map<String, Object> raw = new LinkedHashMap<>();
        raw.put("simulated", true);
        raw.put("metric", req.metric());
        raw.put("value", req.value());
        raw.put("occurredAt", at.toString());
        String payload;
        try {
            payload = mapper.writeValueAsString(raw);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        return ingest(c, "sim-" + UUID.randomUUID(), req.metric(), req.value(), at, payload);
    }

    private PartnerEventDto ingest(Connection c, String key, Metric metric, BigDecimal value,
                                   Instant occurredAt, String raw) {
        var existing = events.findByConnectionIdAndIdempotencyKey(c.getId(), key);
        if (existing.isPresent()) return duplicate(existing.get());

        PartnerEvent e = new PartnerEvent(c, key, metric, value, occurredAt, raw);
        try {
            events.saveAndFlush(e);
        } catch (DataIntegrityViolationException race) {
            // Two concurrent deliveries of the same event: the unique constraint picked a winner.
            return events.findByConnectionIdAndIdempotencyKey(c.getId(), key).map(this::duplicate).orElseThrow(() -> race);
        }
        connections.touch(c.getId(), Instant.now());
        registry.counter("habitloop.partner.events.received", "provider", c.getProvider().name()).increment();
        publish(e, c);
        return PartnerEventDto.of(e, false);
    }

    private PartnerEventDto duplicate(PartnerEvent e) {
        log.info("Duplicate partner event connection={} key={} -> {}", e.getConnectionId(), e.getIdempotencyKey(), e.getId());
        registry.counter("habitloop.partner.events.duplicate").increment();
        return PartnerEventDto.of(e, true);
    }

    /** Builds and publishes PartnerEventReceived; marks the outbox row as published on success. */
    void publish(PartnerEvent e, Connection c) {
        MetricMapping mapping = c.mappingFor(e.getMetric());
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("partnerEventId", e.getId());
        data.put("connectionId", c.getId());
        data.put("provider", c.getProvider());
        data.put("userId", e.getUserId());
        data.put("metric", e.getMetric());
        data.put("value", e.getValue());
        data.put("occurredAt", e.getOccurredAt().toString());
        data.put("timezone", c.getTimezone());
        data.put("activityId", mapping == null ? null : mapping.getActivityId());
        data.put("activityName", mapping == null ? null : mapping.getActivityName());
        data.put("targetValue", mapping == null ? null : mapping.getTargetValue());
        try {
            publisher.publish("PartnerEventReceived", e.getTenantId(), data);
            e.markPublished();
            events.save(e);
        } catch (RuntimeException ex) {
            log.warn("OUTBOX_PENDING partnerEvent={} cause={}", e.getId(), ex.getMessage());
            registry.counter("habitloop.outbox.publish.failures").increment();
        }
    }

    /** Outbox relay: re-publishes events whose inline publish failed (e.g. EventBridge throttling/outage). */
    @Scheduled(fixedDelayString = "${habitloop.outbox.relay-delay-ms:30000}", initialDelay = 30000)
    public int relayUnpublished() {
        var pending = events.findByPublishedFalseAndReceivedAtBeforeOrderByReceivedAt(
                Instant.now().minus(Duration.ofSeconds(relayMinAgeSeconds)), PageRequest.of(0, 50));
        for (PartnerEvent e : pending) {
            connections.findById(e.getConnectionId()).ifPresent(c -> publish(e, c));
        }
        if (!pending.isEmpty()) log.info("Outbox relay processed {} events", pending.size());
        return pending.size();
    }

    private static Metric parseMetric(String s) {
        try {
            return Metric.valueOf(s.toUpperCase());
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("Unknown metric '" + s + "'");
        }
    }

    private static Instant parseInstant(String s) {
        try {
            return Instant.parse(s);
        } catch (DateTimeParseException e) {
            throw ApiException.badRequest("occurredAt must be an ISO-8601 instant");
        }
    }
}
