package com.habitloop.analytics.service;

import com.habitloop.analytics.domain.ActivityMeta;
import com.habitloop.analytics.domain.ActivityStats;
import com.habitloop.analytics.domain.DayRecord;
import com.habitloop.analytics.domain.StatsCalculator;
import com.habitloop.analytics.repo.AnalyticsRepository;
import com.habitloop.analytics.web.Dtos.*;
import com.habitloop.common.security.AuthUser;
import com.habitloop.common.error.ApiException;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * Read side. Streaks depend on "today", so they are computed at read time from the stored day items
 * instead of being frozen at write time.
 */
@Service
public class AnalyticsService {
    private final AnalyticsRepository repo;
    private final Clock clock;

    public AnalyticsService(AnalyticsRepository repo, Clock clock) {
        this.repo = repo;
        this.clock = clock;
    }

    public Summary summary(AuthUser user, int trendDays) {
        List<ActivityMeta> metas = repo.listMeta(user.tenantId().toString(), user.userId().toString());
        Map<String, List<DayRecord>> days = repo.listAllDays(user.tenantId().toString(), user.userId().toString())
                .stream().collect(Collectors.groupingBy(DayRecord::activityId));

        List<ActivitySummary> activities = new ArrayList<>();
        TreeMap<LocalDate, int[]> trend = new TreeMap<>();
        int scheduledToday = 0, doneToday = 0, best = 0;
        double rateSum = 0;
        int active = 0;
        for (ActivityMeta m : metas) {
            LocalDate today = today(m);
            ActivityStats s = StatsCalculator.compute(m, days.getOrDefault(m.activityId(), List.of()), today, Math.max(trendDays, 30));
            activities.add(toSummary(m, s));
            if (!m.active()) {
                continue;
            }
            active++;
            rateSum += s.completionRate();
            best = Math.max(best, s.currentStreak());
            if (m.isScheduledOn(today)) {
                scheduledToday++;
                if ("DONE".equals(s.todayStatus())) doneToday++;
            }
            for (ActivityStats.SeriesPoint p : s.series()) {
                if (p.date().isBefore(today.minusDays(trendDays - 1L))) continue;
                int[] t = trend.computeIfAbsent(p.date(), k -> new int[4]);
                switch (p.status()) {
                    case "DONE" -> { t[0]++; t[1]++; }
                    case "PARTIAL" -> { t[0]++; t[2]++; }
                    case "MISSED" -> { t[0]++; t[3]++; }
                    case "PENDING" -> t[0]++;
                    default -> { }
                }
            }
        }
        activities.sort(Comparator.comparing(ActivitySummary::active).reversed().thenComparing(a -> a.name() == null ? "" : a.name()));
        List<TrendPoint> trendPoints = trend.entrySet().stream().map(e -> {
            int[] t = e.getValue();
            return new TrendPoint(e.getKey(), t[0], t[1], t[2], t[3], t[0] == 0 ? 0 : round((double) t[1] / t[0]));
        }).toList();
        Totals totals = new Totals(active, scheduledToday, doneToday, best, active == 0 ? 0 : round(rateSum / active));
        return new Summary(totals, activities, trendPoints);
    }

    public List<TrendPoint> trends(AuthUser user, int days) {
        return summary(user, days).trend();
    }

    public ActivityDetail activity(AuthUser user, String activityId, int days) {
        String t = user.tenantId().toString(), u = user.userId().toString();
        ActivityMeta m = repo.getMeta(t, u, activityId)
                .orElseThrow(() -> ApiException.notFound("No analytics yet for activity " + activityId));
        ActivityStats s = StatsCalculator.compute(m, repo.listDays(t, u, activityId), today(m), days);
        return new ActivityDetail(toSummary(m, s), s.scheduledDays(), s.doneDays(), s.partialDays(), s.missedDays(),
                s.hourHistogram(), s.bestHour(), s.weekdayStats(), s.series());
    }

    public List<ChallengeProgressEntry> challengeProgress(AuthUser user, String challengeId) {
        var rows = repo.challengeProgress(user.tenantId().toString(), challengeId).stream()
                .sorted(Comparator.<Map<String, software.amazon.awssdk.services.dynamodb.model.AttributeValue>>comparingDouble(r -> -num(r, "doneDays"))
                        .thenComparingDouble(r -> -num(r, "currentStreak")))
                .toList();
        List<ChallengeProgressEntry> out = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            var r = rows.get(i);
            out.add(new ChallengeProgressEntry(i + 1, AnalyticsRepository.str(r, "userId"), AnalyticsRepository.str(r, "activityId"),
                    AnalyticsRepository.str(r, "activityName"), (int) num(r, "doneDays"), (int) num(r, "currentStreak"),
                    (int) num(r, "longestStreak"), num(r, "completionRate"), AnalyticsRepository.str(r, "lastLogDate")));
        }
        return out;
    }

    public List<CohortInsight> cohorts(AuthUser user) {
        return repo.listCohorts(user.tenantId().toString()).stream().map(r -> {
            int done = (int) num(r, "done"), partial = (int) num(r, "partial"), missed = (int) num(r, "missed");
            int total = done + partial + missed;
            return new CohortInsight(AnalyticsRepository.str(r, "SK").substring("COHORT#".length()),
                    (int) num(r, "activities"), done, partial, missed, total == 0 ? 0 : round((double) done / total));
        }).sorted(Comparator.comparing(CohortInsight::cohort)).toList();
    }

    private LocalDate today(ActivityMeta m) {
        return LocalDate.now(clock.withZone(m.zone()));
    }

    private static ActivitySummary toSummary(ActivityMeta m, ActivityStats s) {
        return new ActivitySummary(m.activityId(), m.name(), m.frequency(), m.daysOfWeek(), m.preferredTime(),
                m.timezone(), m.challengeId(), m.active(), s.currentStreak(), s.longestStreak(), s.completionRate(),
                s.todayStatus(), s.lastLogDate(), s.totalLogs());
    }

    private static double num(Map<String, software.amazon.awssdk.services.dynamodb.model.AttributeValue> r, String k) {
        Double v = AnalyticsRepository.num(r, k);
        return v == null ? 0 : v;
    }

    private static double round(double v) {
        return Math.round(v * 1000) / 1000.0;
    }
}
