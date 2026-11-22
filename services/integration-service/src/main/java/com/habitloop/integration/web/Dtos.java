package com.habitloop.integration.web;

import com.habitloop.integration.domain.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class Dtos {
    private Dtos() {}

    public record ProviderDto(Provider id, String name, List<Metric> metrics) {
        public static ProviderDto of(Provider p) { return new ProviderDto(p, p.displayName(), p.metrics()); }
    }

    public record MappingRequest(@NotNull Metric metric, @NotNull UUID activityId,
                                 @NotNull @Positive BigDecimal targetValue) {}

    public record ConnectRequest(@NotNull Provider provider, String timezone,
                                 @NotNull @Size(min = 1, max = 5) List<@Valid MappingRequest> mappings) {}

    public record MappingDto(Metric metric, UUID activityId, String activityName, BigDecimal targetValue) {
        public static MappingDto of(MetricMapping m) {
            return new MappingDto(m.getMetric(), m.getActivityId(), m.getActivityName(), m.getTargetValue());
        }
    }

    public record ConnectionDto(UUID id, Provider provider, String providerName, ConnectionStatus status,
                                String externalUserId, String timezone, String webhookPath, String webhookSecret,
                                Instant createdAt, Instant lastEventAt, List<MappingDto> mappings,
                                Map<EventStatus, Long> stats) {
        public static ConnectionDto of(Connection c, Map<EventStatus, Long> stats) {
            return new ConnectionDto(c.getId(), c.getProvider(), c.getProvider().displayName(), c.getStatus(),
                    c.getExternalUserId(), c.getTimezone(),
                    "/api/webhooks/" + c.getProvider().name().toLowerCase() + "/" + c.getId(),
                    c.getWebhookSecret(), c.getCreatedAt(), c.getLastEventAt(),
                    c.getMappings().stream().map(MappingDto::of).toList(), stats);
        }
    }

    public record TestEventRequest(@NotNull Metric metric, @NotNull @PositiveOrZero BigDecimal value,
                                   Instant occurredAt) {}

    public record PartnerEventDto(UUID id, UUID connectionId, Provider provider, Metric metric, BigDecimal value,
                                  Instant occurredAt, EventStatus status, String reason, UUID activityId,
                                  Instant receivedAt, boolean duplicate) {
        public static PartnerEventDto of(PartnerEvent e, boolean duplicate) {
            return new PartnerEventDto(e.getId(), e.getConnectionId(), e.getProvider(), e.getMetric(), e.getValue(),
                    e.getOccurredAt(), e.getStatus(), e.getReason(), e.getActivityId(), e.getReceivedAt(), duplicate);
        }
    }
}
