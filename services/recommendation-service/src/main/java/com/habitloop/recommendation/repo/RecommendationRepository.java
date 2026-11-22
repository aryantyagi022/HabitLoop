package com.habitloop.recommendation.repo;

import com.habitloop.recommendation.domain.Recommendation;
import com.habitloop.recommendation.domain.RecommendationStatus;
import com.habitloop.recommendation.domain.RecommendationType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RecommendationRepository extends JpaRepository<Recommendation, UUID> {
    List<Recommendation> findByTenantIdAndUserIdOrderByUpdatedAtDesc(UUID tenantId, UUID userId);

    List<Recommendation> findByTenantIdAndUserIdAndStatusOrderByUpdatedAtDesc(UUID tenantId, UUID userId,
                                                                              RecommendationStatus status);

    Optional<Recommendation> findByIdAndTenantIdAndUserId(UUID id, UUID tenantId, UUID userId);

    Optional<Recommendation> findByActivityIdAndTypeAndStatus(UUID activityId, RecommendationType type,
                                                              RecommendationStatus status);

    List<Recommendation> findByActivityIdAndTypeAndStatusAndDecidedAtAfter(UUID activityId, RecommendationType type,
                                                                          RecommendationStatus status, Instant after);
}
