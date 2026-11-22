package com.habitloop.recommendation.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.habitloop.common.error.ApiException;
import com.habitloop.common.events.EventPublisher;
import com.habitloop.common.security.AuthUser;
import com.habitloop.recommendation.client.ActivityClient;
import com.habitloop.recommendation.client.AnalyticsClient;
import com.habitloop.recommendation.client.AnalyticsClient.ActivityDetail;
import com.habitloop.recommendation.client.AnalyticsClient.ActivitySummary;
import com.habitloop.recommendation.domain.Recommendation;
import com.habitloop.recommendation.domain.RecommendationStatus;
import com.habitloop.recommendation.domain.RecommendationType;
import com.habitloop.recommendation.engine.Insight;
import com.habitloop.recommendation.engine.RecommendationEngine;
import com.habitloop.recommendation.engine.Suggestion;
import com.habitloop.recommendation.repo.RecommendationRepository;
import com.habitloop.recommendation.web.Dtos.GenerateResult;
import com.habitloop.recommendation.web.Dtos.RecommendationDto;
import com.habitloop.recommendation.web.Dtos.ScheduleView;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Orchestrates: analytics (read) -> engine (pure rules) -> recommendations table -> activity (write on accept).
 * Generation is on demand because analytics is read with the user's own JWT; a scheduled batch would need
 * a service identity with cross-user read access, which we deliberately avoid (least privilege).
 */
@Service
public class RecommendationService {
    private static final Logger log = LoggerFactory.getLogger(RecommendationService.class);

    private final RecommendationRepository repo;
    private final AnalyticsClient analytics;
    private final ActivityClient activities;
    private final EventPublisher events;
    private final ObjectMapper json;
    private final Clock clock;
    private final int lookbackDays;
    private final int dismissCooldownDays;

    public RecommendationService(RecommendationRepository repo, AnalyticsClient analytics, ActivityClient activities,
                                 EventPublisher events, ObjectMapper json, Clock clock,
                                 @Value("${habitloop.recommendation.lookback-days:28}") int lookbackDays,
                                 @Value("${habitloop.recommendation.dismiss-cooldown-days:7}") int dismissCooldownDays) {
        this.repo = repo;
        this.analytics = analytics;
        this.activities = activities;
        this.events = events;
        this.json = json;
        this.clock = clock;
        this.lookbackDays = lookbackDays;
        this.dismissCooldownDays = dismissCooldownDays;
    }

    @Transactional
    public GenerateResult generate(AuthUser user, UUID onlyActivity) {
        List<ActivitySummary> list = analytics.activities(lookbackDays).stream()
                .filter(ActivitySummary::active)
                .filter(a -> onlyActivity == null || onlyActivity.toString().equals(a.activityId()))
                .toList();
        if (onlyActivity != null && list.isEmpty()) throw ApiException.notFound("Activity not found in analytics");

        Instant now = clock.instant();
        int created = 0, refreshed = 0, skipped = 0;
        for (ActivitySummary s : list) {
            Optional<ActivityDetail> detail = analytics.detail(s.activityId(), lookbackDays);
            if (detail.isEmpty()) continue;
            Insight insight = toInsight(detail.get());
            UUID activityId = UUID.fromString(s.activityId());
            Set<RecommendationType> produced = EnumSet.noneOf(RecommendationType.class);
            for (Suggestion sg : RecommendationEngine.evaluate(insight)) {
                produced.add(sg.type());
                if (recentlyDismissed(activityId, sg, now)) {
                    skipped++;
                    continue;
                }
                Optional<Recommendation> existing = repo.findByActivityIdAndTypeAndStatus(activityId, sg.type(),
                        RecommendationStatus.PENDING);
                Recommendation r = existing.orElseGet(
                        () -> new Recommendation(user.tenantId(), user.userId(), activityId, sg.type(), now));
                apply(r, insight, sg, now);
                repo.save(r);
                if (existing.isPresent()) refreshed++; else created++;
            }
            // Behaviour changed and the rule no longer fires: retract the stale suggestion.
            for (RecommendationType t : RecommendationType.values()) {
                if (!produced.contains(t)) repo.findByActivityIdAndTypeAndStatus(activityId, t,
                        RecommendationStatus.PENDING).ifPresent(repo::delete);
            }
        }
        log.info("Generated recommendations user={} activities={} created={} refreshed={} skipped={}",
                user.userId(), list.size(), created, refreshed, skipped);
        return new GenerateResult(list.size(), created, refreshed, skipped, list(user, RecommendationStatus.PENDING));
    }

    @Transactional(readOnly = true)
    public List<RecommendationDto> list(AuthUser user, RecommendationStatus status) {
        List<Recommendation> rows = status == null
                ? repo.findByTenantIdAndUserIdOrderByUpdatedAtDesc(user.tenantId(), user.userId())
                : repo.findByTenantIdAndUserIdAndStatusOrderByUpdatedAtDesc(user.tenantId(), user.userId(), status);
        return rows.stream().map(this::toDto).toList();
    }

    @Transactional(readOnly = true)
    public RecommendationDto get(AuthUser user, UUID id) { return toDto(owned(user, id)); }

    /**
     * Applies the suggestion through activity-service's API, then records the decision. If the remote call
     * fails nothing is marked accepted, so the user can simply retry.
     */
    @Transactional
    public RecommendationDto accept(AuthUser user, UUID id) {
        Recommendation r = pending(user, id);
        List<DayOfWeek> days = parseDays(r.getSuggestedDays());
        activities.updateSchedule(r.getActivityId(), r.getSuggestedFrequency(), days,
                LocalTime.parse(r.getSuggestedTime()));
        Instant now = clock.instant();
        r.decide(RecommendationStatus.ACCEPTED, now);
        // Other open suggestions were computed against the old schedule; drop them so they get recomputed.
        for (RecommendationType t : RecommendationType.values()) {
            if (t != r.getType()) repo.findByActivityIdAndTypeAndStatus(r.getActivityId(), t,
                    RecommendationStatus.PENDING).ifPresent(repo::delete);
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("recommendationId", r.getId());
        data.put("userId", r.getUserId());
        data.put("activityId", r.getActivityId());
        data.put("type", r.getType().name());
        data.put("suggestedFrequency", r.getSuggestedFrequency());
        data.put("suggestedDays", days);
        data.put("suggestedTime", r.getSuggestedTime());
        data.put("confidence", r.getConfidence());
        events.publish("RecommendationAccepted", user.tenantId(), data);
        return toDto(r);
    }

    @Transactional
    public RecommendationDto dismiss(AuthUser user, UUID id) {
        Recommendation r = pending(user, id);
        r.decide(RecommendationStatus.DISMISSED, clock.instant());
        return toDto(r);
    }

    private boolean recentlyDismissed(UUID activityId, Suggestion sg, Instant now) {
        String days = joinDays(sg.suggestedDays());
        String time = sg.suggestedTime().toString();
        return repo.findByActivityIdAndTypeAndStatusAndDecidedAtAfter(activityId, sg.type(),
                        RecommendationStatus.DISMISSED, now.minus(Duration.ofDays(dismissCooldownDays)))
                .stream().anyMatch(d -> Objects.equals(d.getSuggestedFrequency(), sg.suggestedFrequency())
                        && Objects.equals(d.getSuggestedDays(), days) && Objects.equals(d.getSuggestedTime(), time));
    }

    private void apply(Recommendation r, Insight in, Suggestion sg, Instant now) {
        String evidence;
        try {
            evidence = json.writeValueAsString(sg.evidence());
        } catch (JsonProcessingException e) {
            evidence = "{}";
        }
        r.refresh(in.name(), sg.title(), sg.rationale(), sg.confidence(), in.frequency(),
                "DAILY".equals(in.frequency()) ? null : joinDays(in.days().stream().sorted().toList()),
                in.preferredTime() == null ? null : in.preferredTime().toString(),
                sg.suggestedFrequency(), joinDays(sg.suggestedDays()), sg.suggestedTime().toString(), evidence, now);
    }

    static Insight toInsight(ActivityDetail d) {
        ActivitySummary a = d.activity();
        String freq = a.frequency() == null ? "DAILY" : a.frequency();
        Set<DayOfWeek> days = "DAILY".equals(freq) || a.daysOfWeek() == null || a.daysOfWeek().isBlank()
                ? EnumSet.allOf(DayOfWeek.class)
                : EnumSet.copyOf(parseDays(a.daysOfWeek()));
        Map<DayOfWeek, Insight.DayStat> ws = new EnumMap<>(DayOfWeek.class);
        if (d.weekdayStats() != null) d.weekdayStats().forEach((k, v) ->
                ws.put(DayOfWeek.valueOf(k), new Insight.DayStat(v.scheduled(), v.done())));
        int[] hist = d.hourHistogram() == null || d.hourHistogram().length != 24 ? new int[24] : d.hourHistogram();
        LocalTime pref = a.preferredTime() == null || a.preferredTime().isBlank() ? null
                : LocalTime.parse(a.preferredTime());
        double rate = d.scheduledDays() == 0 ? 0 : (double) d.doneDays() / d.scheduledDays();
        return new Insight(a.activityId(), a.name(), freq, days, pref, rate, d.scheduledDays(), d.doneDays(),
                hist, ws);
    }

    private Recommendation owned(AuthUser user, UUID id) {
        return repo.findByIdAndTenantIdAndUserId(id, user.tenantId(), user.userId())
                .orElseThrow(() -> ApiException.notFound("Recommendation not found"));
    }

    private Recommendation pending(AuthUser user, UUID id) {
        Recommendation r = owned(user, id);
        if (r.getStatus() != RecommendationStatus.PENDING)
            throw ApiException.conflict("Recommendation already " + r.getStatus().name().toLowerCase());
        return r;
    }

    private RecommendationDto toDto(Recommendation r) {
        return new RecommendationDto(r.getId(), r.getActivityId(), r.getActivityName(), r.getType(), r.getStatus(),
                r.getTitle(), r.getRationale(), r.getConfidence(),
                new ScheduleView(r.getCurrentFrequency(), splitDays(r.getCurrentDays()), r.getCurrentTime()),
                new ScheduleView(r.getSuggestedFrequency(), splitDays(r.getSuggestedDays()), r.getSuggestedTime()),
                parseEvidence(r.getEvidence()), r.getCreatedAt(), r.getUpdatedAt(), r.getDecidedAt());
    }

    private Map<String, Object> parseEvidence(String s) {
        if (s == null || s.isBlank()) return Map.of();
        try {
            return json.readValue(s, new TypeReference<>() {});
        } catch (JsonProcessingException e) {
            return Map.of();
        }
    }

    static String joinDays(List<DayOfWeek> days) {
        return days == null || days.isEmpty() ? null : days.stream().map(Enum::name).collect(Collectors.joining(","));
    }

    static List<DayOfWeek> parseDays(String s) {
        if (s == null || s.isBlank()) return List.of();
        return Arrays.stream(s.split(",")).map(String::trim).filter(x -> !x.isEmpty()).map(DayOfWeek::valueOf)
                .sorted().toList();
    }

    private static List<String> splitDays(String s) { return parseDays(s).stream().map(Enum::name).toList(); }
}
