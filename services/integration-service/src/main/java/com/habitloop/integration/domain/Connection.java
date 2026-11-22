package com.habitloop.integration.domain;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "connections")
public class Connection {
    @Id
    private UUID id;
    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;
    @Column(name = "user_id", nullable = false)
    private UUID userId;
    @Enumerated(EnumType.STRING)
    private Provider provider;
    @Enumerated(EnumType.STRING)
    private ConnectionStatus status;
    @Column(name = "external_user_id")
    private String externalUserId;
    private String timezone;
    @Column(name = "webhook_secret")
    private String webhookSecret;
    @Column(name = "created_at")
    private Instant createdAt;
    @Column(name = "last_event_at")
    private Instant lastEventAt;

    @OneToMany(mappedBy = "connection", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    private List<MetricMapping> mappings = new ArrayList<>();

    protected Connection() {}

    public Connection(UUID tenantId, UUID userId, Provider provider, String timezone, String webhookSecret) {
        this.id = UUID.randomUUID();
        this.tenantId = tenantId;
        this.userId = userId;
        this.provider = provider;
        this.timezone = timezone;
        this.webhookSecret = webhookSecret;
        this.externalUserId = provider.name().toLowerCase() + "-" + id.toString().substring(0, 8);
        this.status = ConnectionStatus.ACTIVE;
        this.createdAt = Instant.now();
    }

    public void reconnect(String timezone, String webhookSecret) {
        this.status = ConnectionStatus.ACTIVE;
        this.timezone = timezone;
        this.webhookSecret = webhookSecret;
    }

    public void disconnect() { this.status = ConnectionStatus.DISCONNECTED; }

    public boolean isActive() { return status == ConnectionStatus.ACTIVE; }

    public void touch() { this.lastEventAt = Instant.now(); }

    public void replaceMappings(List<MetricMapping> next) {
        mappings.clear();
        next.forEach(m -> { m.attach(this); mappings.add(m); });
    }

    public MetricMapping mappingFor(Metric metric) {
        return mappings.stream().filter(m -> m.getMetric() == metric).findFirst().orElse(null);
    }

    public UUID getId() { return id; }
    public UUID getTenantId() { return tenantId; }
    public UUID getUserId() { return userId; }
    public Provider getProvider() { return provider; }
    public ConnectionStatus getStatus() { return status; }
    public String getExternalUserId() { return externalUserId; }
    public String getTimezone() { return timezone; }
    public String getWebhookSecret() { return webhookSecret; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getLastEventAt() { return lastEventAt; }
    public List<MetricMapping> getMappings() { return mappings; }
}
