package com.habitloop.recommendation.engine;

import com.habitloop.recommendation.domain.RecommendationType;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;

public record Suggestion(RecommendationType type, String title, String rationale, double confidence,
                         String suggestedFrequency, List<DayOfWeek> suggestedDays, LocalTime suggestedTime,
                         Map<String, Object> evidence) {
}
