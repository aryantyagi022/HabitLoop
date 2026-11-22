package com.habitloop.integration.repo;

import com.habitloop.integration.domain.Connection;
import com.habitloop.integration.domain.Provider;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ConnectionRepository extends JpaRepository<Connection, UUID> {
    List<Connection> findByTenantIdAndUserIdOrderByCreatedAt(UUID tenantId, UUID userId);
    Optional<Connection> findByTenantIdAndUserIdAndId(UUID tenantId, UUID userId, UUID id);
    @Modifying
    @Transactional
    @Query("update Connection c set c.lastEventAt = ?2 where c.id = ?1")
    void touch(UUID id, Instant at);

    Optional<Connection> findByTenantIdAndUserIdAndProvider(UUID tenantId, UUID userId, Provider provider);
}
