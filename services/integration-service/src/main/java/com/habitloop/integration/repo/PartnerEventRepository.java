package com.habitloop.integration.repo;

import com.habitloop.integration.domain.PartnerEvent;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PartnerEventRepository extends JpaRepository<PartnerEvent, UUID> {
    Optional<PartnerEvent> findByConnectionIdAndIdempotencyKey(UUID connectionId, String idempotencyKey);
    Optional<PartnerEvent> findByTenantIdAndId(UUID tenantId, UUID id);
    List<PartnerEvent> findByTenantIdAndUserIdOrderByReceivedAtDesc(UUID tenantId, UUID userId, Pageable page);
    List<PartnerEvent> findByPublishedFalseAndReceivedAtBeforeOrderByReceivedAt(java.time.Instant cutoff, Pageable page);

    @Query("select e.connectionId, e.status, count(e) from PartnerEvent e " +
           "where e.tenantId = ?1 and e.userId = ?2 group by e.connectionId, e.status")
    List<Object[]> countByConnectionAndStatus(UUID tenantId, UUID userId);
}
