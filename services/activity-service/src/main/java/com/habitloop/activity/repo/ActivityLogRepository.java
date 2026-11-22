package com.habitloop.activity.repo;

import com.habitloop.activity.domain.ActivityLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ActivityLogRepository extends JpaRepository<ActivityLog, UUID> {
    Optional<ActivityLog> findByActivityIdAndDate(UUID activityId, LocalDate date);
    List<ActivityLog> findByTenantIdAndActivityIdAndDateBetweenOrderByDateDesc(UUID tenantId, UUID activityId,
                                                                               LocalDate from, LocalDate to);
    List<ActivityLog> findByTenantIdAndUserIdAndDateBetweenOrderByDateDesc(UUID tenantId, UUID userId,
                                                                          LocalDate from, LocalDate to);
    List<ActivityLog> findByActivityIdInAndDate(Collection<UUID> activityIds, LocalDate date);
}
