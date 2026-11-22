package com.habitloop.user.repo;

import com.habitloop.user.domain.Tenant;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface TenantRepository extends JpaRepository<Tenant, UUID> {
    Optional<Tenant> findByJoinCodeIgnoreCase(String joinCode);
    boolean existsBySlug(String slug);
}
