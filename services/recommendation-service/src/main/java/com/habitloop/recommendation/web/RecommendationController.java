package com.habitloop.recommendation.web;

import com.habitloop.common.security.CurrentUser;
import com.habitloop.recommendation.domain.RecommendationStatus;
import com.habitloop.recommendation.service.RecommendationService;
import com.habitloop.recommendation.web.Dtos.GenerateResult;
import com.habitloop.recommendation.web.Dtos.RecommendationDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/recommendations")
@Tag(name = "Recommendations", description = "Explainable timing and frequency suggestions based on your history")
public class RecommendationController {
    private final RecommendationService service;

    public RecommendationController(RecommendationService service) {
        this.service = service;
    }

    @PostMapping("/generate")
    @Operation(summary = "Analyse recent history (all active habits, or one) and create/refresh suggestions")
    public GenerateResult generate(@RequestParam(required = false) UUID activityId) {
        return service.generate(CurrentUser.get(), activityId);
    }

    @GetMapping
    @Operation(summary = "List your recommendations, optionally filtered by status")
    public List<RecommendationDto> list(@RequestParam(required = false) RecommendationStatus status) {
        return service.list(CurrentUser.get(), status);
    }

    @GetMapping("/{id}")
    public RecommendationDto get(@PathVariable UUID id) { return service.get(CurrentUser.get(), id); }

    @PostMapping("/{id}/accept")
    @Operation(summary = "Accept: applies the suggested schedule to the habit via activity-service")
    public RecommendationDto accept(@PathVariable UUID id) { return service.accept(CurrentUser.get(), id); }

    @PostMapping("/{id}/dismiss")
    @Operation(summary = "Dismiss: the same suggestion is not shown again during the cooldown period")
    public RecommendationDto dismiss(@PathVariable UUID id) { return service.dismiss(CurrentUser.get(), id); }
}
