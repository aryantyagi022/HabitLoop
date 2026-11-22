package com.habitloop.user.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "tenants")
public class Tenant {
    @Id
    private UUID id;
    private String name;
    private String slug;
    @Column(name = "join_code")
    private String joinCode;
    @Column(name = "created_at")
    private Instant createdAt;

    protected Tenant() {}

    public Tenant(String name, String slug, String joinCode) {
        this.id = UUID.randomUUID();
        this.name = name;
        this.slug = slug;
        this.joinCode = joinCode;
        this.createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public String getName() { return name; }
    public String getSlug() { return slug; }
    public String getJoinCode() { return joinCode; }
    public Instant getCreatedAt() { return createdAt; }
}
