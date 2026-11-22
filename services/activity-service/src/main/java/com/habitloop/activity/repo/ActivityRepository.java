package com.habitloop.activity.repo;

import com.habitloop.activity.domain.Activity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ActivityRepository extends JpaRepository<Activity, UUID> {
    List<Activity> findByTenantIdAndUserIdAndActiveTrueOrderByPreferredTime(UUID tenantId, UUID userId);
    Optional<Activity> findByTenantIdAndUserIdAndId(UUID tenantId, UUID userId, UUID id);
    Optional<Activity> findByTenantIdAndId(UUID tenantId, UUID id);
}
