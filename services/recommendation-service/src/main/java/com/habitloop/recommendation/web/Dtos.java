package com.habitloop.recommendation.web;

import com.habitloop.recommendation.domain.RecommendationStatus;
import com.habitloop.recommendation.domain.RecommendationType;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class Dtos {
    private Dtos() {}

    public record ScheduleView(String frequency, List<String> daysOfWeek, String preferredTime) {}

    public record RecommendationDto(UUID id, UUID activityId, String activityName, RecommendationType type,
                                    RecommendationStatus status, String title, String rationale, double confidence,
                                    ScheduleView current, ScheduleView suggested, Map<String, Object> evidence,
                                    Instant createdAt, Instant updatedAt, Instant decidedAt) {}

    public record GenerateResult(int activitiesAnalysed, int created, int refreshed, int skipped,
                                 List<RecommendationDto> pending) {}
}
