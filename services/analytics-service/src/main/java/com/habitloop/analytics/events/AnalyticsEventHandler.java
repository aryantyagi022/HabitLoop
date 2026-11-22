package com.habitloop.analytics.events;

import com.fasterxml.jackson.databind.JsonNode;
import com.habitloop.analytics.domain.ActivityMeta;
import com.habitloop.analytics.domain.ActivityStats;
import com.habitloop.analytics.domain.DayRecord;
import com.habitloop.analytics.domain.StatsCalculator;
import com.habitloop.analytics.repo.AnalyticsRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.IsoFields;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Consumes activity events from analytics-queue and maintains the DynamoDB read model.
 * Idempotency: the event id is checked first and marked only after success, so a crash mid-way leads to a
 * retry. All writes are naturally idempotent (same occurredAt -> same item, cohort delta 0 when status is
 * unchanged) except the "activities" cohort counter, which the processed-marker protects.
 */
@Component
public class AnalyticsEventHandler {
    private static final Logger log = LoggerFactory.getLogger(AnalyticsEventHandler.class);
    private final AnalyticsRepository repo;
    private final Clock clock;

    public AnalyticsEventHandler(AnalyticsRepository repo, Clock clock) {
        this.repo = repo;
        this.clock = clock;
    }

    public void handle(String detailType, JsonNode envelope) {
        String eventId = envelope.path("eventId").asText(null);
        if (eventId != null && repo.isProcessed(eventId)) {
            log.info("Skipping duplicate event {}", eventId);
            return;
        }
        JsonNode data = envelope.path("data");
        long occurredAt = occurredAt(envelope);
        ActivityMeta meta = toMeta(envelope, data);

        switch (detailType) {
            case "ActivityCreated" -> {
                repo.putMeta(meta, occurredAt);
                if (meta.createdDate() != null) {
                    repo.adjustCohort(meta.tenantId(), cohortOf(meta.createdDate()), Map.of("activities", 1));
                }
            }
            case "ActivityUpdated", "ActivityScheduleChanged", "ActivityArchived" -> {
                repo.putMeta(meta, occurredAt);
                refreshChallenge(meta);
            }
            case "ActivityLogged" -> {
                repo.putMeta(meta, occurredAt);
                DayRecord day = new DayRecord(meta.activityId(), LocalDate.parse(data.path("date").asText()),
                        data.path("status").asText(),
                        data.hasNonNull("value") ? data.get("value").asDouble() : null,
                        data.hasNonNull("hour") ? data.get("hour").asInt() : null,
                        data.path("source").asText("MANUAL"));
                var res = repo.upsertDay(meta.tenantId(), meta.userId(), day,
                        data.path("weekday").asText(day.date().getDayOfWeek().name()), occurredAt);
                if (res.applied()) {
                    if (meta.createdDate() != null) {
                        repo.adjustCohort(meta.tenantId(), cohortOf(meta.createdDate()), statusDelta(res.previousStatus(), day.status()));
                    }
                    refreshChallenge(meta);
                } else {
                    log.info("Ignored out-of-order log for activity {} on {}", meta.activityId(), day.date());
                }
            }
            default -> log.debug("Ignoring {}", detailType);
        }
        if (eventId != null) {
            repo.markProcessed(eventId);
        }
    }

    static Map<String, Integer> statusDelta(String previous, String current) {
        Map<String, Integer> d = new HashMap<>();
        if (previous != null && previous.equals(current)) {
            return d;
        }
        if (previous != null) {
            d.merge(previous.toLowerCase(Locale.ROOT), -1, Integer::sum);
        }
        d.merge(current.toLowerCase(Locale.ROOT), 1, Integer::sum);
        return d;
    }

    static String cohortOf(LocalDate date) {
        return String.format("%d-W%02d", date.get(IsoFields.WEEK_BASED_YEAR), date.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR));
    }

    private void refreshChallenge(ActivityMeta meta) {
        if (meta.challengeId() == null) {
            return;
        }
        var days = repo.listDays(meta.tenantId(), meta.userId(), meta.activityId());
        LocalDate today = LocalDate.now(clock.withZone(meta.zone()));
        ActivityStats s = StatsCalculator.compute(meta, days, today, 30);
        int totalDone = (int) days.stream().filter(DayRecord::done).count();
        repo.putChallengeProgress(meta.tenantId(), meta.challengeId(), meta.userId(), meta.activityId(), meta.name(),
                totalDone, s.currentStreak(), s.longestStreak(), s.completionRate(), s.lastLogDate());
    }

    private long occurredAt(JsonNode env) {
        JsonNode o = env.path("occurredAt");
        try {
            if (o.isNumber()) {
                return o.asLong();
            }
            if (o.isTextual()) {
                return Instant.parse(o.asText()).toEpochMilli();
            }
        } catch (Exception ignored) {
            // fall through
        }
        return clock.millis();
    }

    private static ActivityMeta toMeta(JsonNode env, JsonNode d) {
        String created = d.path("createdDate").asText(null);
        return new ActivityMeta(
                d.path("tenantId").asText(env.path("tenantId").asText()),
                d.path("userId").asText(),
                d.path("activityId").asText(),
                d.path("activityName").asText(null),
                d.path("frequency").asText("DAILY"),
                d.path("daysOfWeek").asText(null),
                d.path("preferredTime").asText(null),
                d.path("timezone").asText("UTC"),
                created == null ? null : LocalDate.parse(created),
                d.hasNonNull("challengeId") ? d.get("challengeId").asText() : null,
                d.path("active").asBoolean(true));
    }
}
