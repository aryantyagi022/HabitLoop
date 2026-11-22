package com.habitloop.analytics.web;

import com.habitloop.analytics.service.AnalyticsService;
import com.habitloop.analytics.web.Dtos.*;
import com.habitloop.common.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/analytics")
@Tag(name = "Analytics", description = "Streaks, completion trends, challenge progress and cohort insights")
public class AnalyticsController {
    private final AnalyticsService service;

    public AnalyticsController(AnalyticsService service) {
        this.service = service;
    }

    @GetMapping("/summary")
    @Operation(summary = "Dashboard summary: totals, per-activity streaks and a daily trend")
    public Summary summary(@RequestParam(defaultValue = "14") int days) {
        return service.summary(CurrentUser.get(), clamp(days));
    }

    @GetMapping("/trends")
    @Operation(summary = "Daily completion trend across all active activities")
    public List<TrendPoint> trends(@RequestParam(defaultValue = "30") int days) {
        return service.trends(CurrentUser.get(), clamp(days));
    }

    @GetMapping("/activities/{activityId}")
    @Operation(summary = "Per-activity detail: daily series (with inferred missed days), hour and weekday histograms")
    public ActivityDetail activity(@PathVariable String activityId, @RequestParam(defaultValue = "30") int days) {
        return service.activity(CurrentUser.get(), activityId, clamp(days));
    }

    @GetMapping("/challenges/{challengeId}/progress")
    @Operation(summary = "Challenge leaderboard ranked by completed days, then current streak")
    public List<ChallengeProgressEntry> challengeProgress(@PathVariable String challengeId) {
        return service.challengeProgress(CurrentUser.get(), challengeId);
    }

    @GetMapping("/cohorts")
    @Operation(summary = "Tenant cohort insights grouped by the ISO week an activity was created (aggregates only)")
    public List<CohortInsight> cohorts() {
        return service.cohorts(CurrentUser.get());
    }

    private static int clamp(int days) {
        return Math.max(1, Math.min(days, 180));
    }
}
