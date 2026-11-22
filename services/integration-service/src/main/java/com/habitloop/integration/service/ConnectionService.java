package com.habitloop.integration.service;

import com.habitloop.common.error.ApiException;
import com.habitloop.common.security.AuthUser;
import com.habitloop.integration.client.ActivityClient;
import com.habitloop.integration.domain.*;
import com.habitloop.integration.repo.ConnectionRepository;
import com.habitloop.integration.repo.PartnerEventRepository;
import com.habitloop.integration.web.Dtos.*;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.*;

@Service
public class ConnectionService {
    private static final SecureRandom RANDOM = new SecureRandom();

    private final ConnectionRepository connections;
    private final PartnerEventRepository events;
    private final ActivityClient activityClient;

    public ConnectionService(ConnectionRepository connections, PartnerEventRepository events,
                             ActivityClient activityClient) {
        this.connections = connections;
        this.events = events;
        this.activityClient = activityClient;
    }

    public List<ProviderDto> providers() {
        return Arrays.stream(Provider.values()).map(ProviderDto::of).toList();
    }

    @Transactional(readOnly = true)
    public List<ConnectionDto> list(AuthUser user) {
        Map<UUID, Map<EventStatus, Long>> stats = stats(user);
        return connections.findByTenantIdAndUserIdOrderByCreatedAt(user.tenantId(), user.userId()).stream()
                .map(c -> ConnectionDto.of(c, stats.getOrDefault(c.getId(), Map.of())))
                .toList();
    }

    @Transactional
    public ConnectionDto connect(AuthUser user, ConnectRequest req) {
        String tz = zone(req.timezone());
        List<MetricMapping> mappings = buildMappings(req.provider(), req.mappings());
        Connection c = connections.findByTenantIdAndUserIdAndProvider(user.tenantId(), user.userId(), req.provider())
                .map(existing -> {
                    if (existing.isActive()) throw ApiException.conflict(req.provider() + " is already connected");
                    existing.reconnect(tz, newSecret());
                    return existing;
                })
                .orElseGet(() -> new Connection(user.tenantId(), user.userId(), req.provider(), tz, newSecret()));
        c.replaceMappings(mappings);
        connections.save(c);
        return ConnectionDto.of(c, Map.of());
    }

    @Transactional
    public ConnectionDto updateMappings(AuthUser user, UUID id, List<MappingRequest> req) {
        Connection c = owned(user, id);
        if (req == null || req.isEmpty()) throw ApiException.badRequest("At least one mapping is required");
        c.replaceMappings(buildMappings(c.getProvider(), req));
        return ConnectionDto.of(c, stats(user).getOrDefault(c.getId(), Map.of()));
    }

    @Transactional
    public void disconnect(AuthUser user, UUID id) {
        owned(user, id).disconnect();
    }

    @Transactional(readOnly = true)
    public List<PartnerEventDto> recentEvents(AuthUser user, int limit) {
        return events.findByTenantIdAndUserIdOrderByReceivedAtDesc(user.tenantId(), user.userId(),
                        PageRequest.of(0, Math.min(Math.max(limit, 1), 100)))
                .stream().map(e -> PartnerEventDto.of(e, false)).toList();
    }

    Connection owned(AuthUser user, UUID id) {
        return connections.findByTenantIdAndUserIdAndId(user.tenantId(), user.userId(), id)
                .orElseThrow(() -> ApiException.notFound("Connection not found"));
    }

    private List<MetricMapping> buildMappings(Provider provider, List<MappingRequest> req) {
        Set<Metric> seen = new HashSet<>();
        List<MetricMapping> out = new ArrayList<>();
        for (MappingRequest m : req) {
            if (!provider.supports(m.metric()))
                throw ApiException.badRequest(provider + " does not provide " + m.metric());
            if (!seen.add(m.metric())) throw ApiException.badRequest("Duplicate mapping for " + m.metric());
            String name = activityClient.requireOwnedActivity(m.activityId());
            out.add(new MetricMapping(m.metric(), m.activityId(), name, m.targetValue()));
        }
        return out;
    }

    private Map<UUID, Map<EventStatus, Long>> stats(AuthUser user) {
        Map<UUID, Map<EventStatus, Long>> out = new HashMap<>();
        for (Object[] row : events.countByConnectionAndStatus(user.tenantId(), user.userId())) {
            out.computeIfAbsent((UUID) row[0], k -> new EnumMap<>(EventStatus.class))
                    .put((EventStatus) row[1], (Long) row[2]);
        }
        return out;
    }

    private static String zone(String tz) {
        if (tz == null || tz.isBlank()) return "UTC";
        try {
            return ZoneId.of(tz).getId();
        } catch (DateTimeException e) {
            throw ApiException.badRequest("Unknown timezone " + tz);
        }
    }

    private static String newSecret() {
        byte[] b = new byte[32];
        RANDOM.nextBytes(b);
        return "whsec_" + Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }
}
