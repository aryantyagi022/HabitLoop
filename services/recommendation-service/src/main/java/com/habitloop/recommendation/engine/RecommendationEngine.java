package com.habitloop.recommendation.engine;

import com.habitloop.recommendation.domain.RecommendationType;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.format.TextStyle;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Explainable, rule-based recommendations. Every suggestion carries the numbers that triggered it
 * (evidence) so the UI can show *why*, which matters more for trust than model sophistication.
 *
 * Rules
 *  1. TIME_SHIFT       - >=40% of completed, timed logs fall in one hour that differs from the
 *                        scheduled time by >=1h -> suggest that hour.
 *  2. FREQUENCY_ADJUST - completion < 50%  -> drop weekdays with <34% success (keep >=2 days);
 *                        completion >= 90% -> add one well-spaced day.
 * Nothing is suggested until there are enough data points (cold-start guard).
 */
public final class RecommendationEngine {
    static final int MIN_SCHEDULED_DAYS = 5;
    static final int MIN_TIMED_LOGS = 3;
    static final double TIME_SHARE = 0.40;
    static final double LOW_COMPLETION = 0.50;
    static final double HIGH_COMPLETION = 0.90;
    static final int MIN_DAYS_FOR_INCREASE = 8;
    static final double WEAK_DAY_RATE = 0.30;
    static final int MIN_KEPT_DAYS = 2;

    private RecommendationEngine() {
    }

    public static List<Suggestion> evaluate(Insight in) {
        if (in.scheduledDays() < MIN_SCHEDULED_DAYS) return List.of();
        List<Suggestion> out = new ArrayList<>();
        timeShift(in).ifPresent(out::add);
        frequency(in).ifPresent(out::add);
        return out;
    }

    static Optional<Suggestion> timeShift(Insight in) {
        int[] h = in.hourHistogram();
        int total = Arrays.stream(h).sum();
        if (total < MIN_TIMED_LOGS) return Optional.empty();
        int best = 0;
        for (int i = 1; i < 24; i++) if (h[i] > h[best]) best = i;
        double share = (double) h[best] / total;
        if (share < TIME_SHARE) return Optional.empty();
        Integer current = in.preferredTime() == null ? null : in.preferredTime().getHour();
        if (current != null && current == best) return Optional.empty();

        LocalTime target = LocalTime.of(best, 0);
        int atCurrent = current == null ? 0 : h[current];
        String rationale = String.format(
                "You completed %d of %d timed check-ins around %s%s. Scheduling it then matches your real routine.",
                h[best], total, target, current == null ? "" : ", but it is planned for " + in.preferredTime()
                        + (atCurrent == 0 ? " where you have no completions" : " (" + atCurrent + " completions there)"));
        double confidence = round(Math.min(0.95, share * (0.6 + 0.4 * Math.min(1, total / 10.0))));
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("bestHour", best);
        evidence.put("completionsAtBestHour", h[best]);
        evidence.put("timedCompletions", total);
        evidence.put("currentHour", current);
        evidence.put("completionsAtCurrentHour", atCurrent);
        return Optional.of(new Suggestion(RecommendationType.TIME_SHIFT,
                "Move \"" + in.name() + "\" to " + target, rationale, confidence,
                in.frequency(), daysFor(in.frequency(), in.days()), target, evidence));
    }

    static Optional<Suggestion> frequency(Insight in) {
        double rate = in.completionRate();
        if (rate < LOW_COMPLETION) return reduce(in);
        if (rate >= HIGH_COMPLETION && in.scheduledDays() >= MIN_DAYS_FOR_INCREASE && in.days().size() < 7)
            return increase(in);
        return Optional.empty();
    }

    private static Optional<Suggestion> reduce(Insight in) {
        double rate = in.completionRate();
        Set<DayOfWeek> current = in.days();
        if (current.size() <= MIN_KEPT_DAYS) return Optional.empty();
        Map<DayOfWeek, Insight.DayStat> ws = in.weekdayStats();
        Comparator<DayOfWeek> strongestFirst = Comparator
                .comparingDouble((DayOfWeek d) -> -stat(ws, d).rate())
                .thenComparingInt(d -> -stat(ws, d).done())
                .thenComparing(Comparator.naturalOrder());

        List<DayOfWeek> weak = current.stream()
                .filter(d -> stat(ws, d).scheduled() >= 2 && stat(ws, d).rate() < WEAK_DAY_RATE)
                .sorted().toList();
        final List<DayOfWeek> keep;
        if (!weak.isEmpty()) {
            List<DayOfWeek> rest = current.stream().filter(d -> !weak.contains(d)).sorted().toList();
            keep = rest.size() >= MIN_KEPT_DAYS ? rest
                    : current.stream().sorted(strongestFirst).limit(MIN_KEPT_DAYS).sorted().toList();
        } else {
            // Uniformly low completion: aim for a target the user is already close to hitting.
            int k = Math.max(MIN_KEPT_DAYS, (int) Math.ceil(current.size() * rate) + 1);
            if (k >= current.size()) return Optional.empty();
            keep = current.stream().sorted(strongestFirst).limit(k).sorted().toList();
        }
        List<DayOfWeek> dropped = current.stream().filter(d -> !keep.contains(d)).sorted().toList();
        if (dropped.isEmpty()) return Optional.empty();

        String rationale = String.format(
                "Only %d%% of scheduled days were completed (%d of %d). %s %s your weakest. "
                        + "Focusing on %s keeps the streak achievable.",
                pct(rate), in.doneDays(), in.scheduledDays(), describe(dropped, ws),
                dropped.size() == 1 ? "is" : "are", names(keep));
        double confidence = round(Math.min(0.9, 0.55 + (LOW_COMPLETION - rate)) * dataWeight(in));
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("completionRate", rate);
        evidence.put("droppedDays", dropped);
        evidence.put("weekdayStats", ws);
        return Optional.of(new Suggestion(RecommendationType.FREQUENCY_ADJUST,
                "Focus \"" + in.name() + "\" on " + keep.size() + " days a week", rationale, confidence,
                "WEEKLY", keep, timeOrDefault(in), evidence));
    }

    private static Optional<Suggestion> increase(Insight in) {
        Set<DayOfWeek> current = in.days();
        // Pick the free day furthest from existing ones so effort stays spread across the week.
        DayOfWeek add = Arrays.stream(DayOfWeek.values()).filter(d -> !current.contains(d))
                .max(Comparator.comparingInt((DayOfWeek d) -> gap(d, current))
                        .thenComparing(Comparator.<DayOfWeek>naturalOrder()))
                .orElseThrow();
        List<DayOfWeek> next = new ArrayList<>(current);
        next.add(add);
        Collections.sort(next);
        boolean daily = next.size() == 7;
        String rationale = String.format(
                "You completed %d%% of scheduled days (%d of %d). You are ready for a step up: add %s.",
                pct(in.completionRate()), in.doneDays(), in.scheduledDays(), label(add));
        double confidence = round(Math.min(0.85, 0.5 + (in.completionRate() - HIGH_COMPLETION) * 3) * dataWeight(in));
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("completionRate", in.completionRate());
        evidence.put("addedDay", add);
        return Optional.of(new Suggestion(RecommendationType.FREQUENCY_ADJUST,
                "Add " + label(add) + " to \"" + in.name() + "\"", rationale, confidence,
                daily ? "DAILY" : "WEEKLY", daily ? List.of() : next, timeOrDefault(in), evidence));
    }

    /** Schedule updates need a time; keep the user's, else use the hour they usually complete it. */
    static LocalTime timeOrDefault(Insight in) {
        if (in.preferredTime() != null) return in.preferredTime();
        int[] h = in.hourHistogram();
        int best = 0;
        for (int i = 1; i < 24; i++) if (h[i] > h[best]) best = i;
        return h[best] > 0 ? LocalTime.of(best, 0) : LocalTime.of(8, 0);
    }

    private static int gap(DayOfWeek d, Set<DayOfWeek> scheduled) {
        return scheduled.stream().mapToInt(s -> {
            int diff = Math.abs(s.getValue() - d.getValue());
            return Math.min(diff, 7 - diff);
        }).min().orElse(7);
    }

    private static List<DayOfWeek> daysFor(String frequency, Set<DayOfWeek> days) {
        return "DAILY".equals(frequency) ? List.of() : days.stream().sorted().toList();
    }

    private static Insight.DayStat stat(Map<DayOfWeek, Insight.DayStat> ws, DayOfWeek d) {
        return ws.getOrDefault(d, new Insight.DayStat(0, 0));
    }

    private static String describe(List<DayOfWeek> days, Map<DayOfWeek, Insight.DayStat> ws) {
        return days.stream().map(d -> label(d) + " (" + stat(ws, d).done() + "/" + stat(ws, d).scheduled() + ")")
                .collect(Collectors.joining(", "));
    }

    private static String names(List<DayOfWeek> days) {
        return days.stream().map(RecommendationEngine::label).collect(Collectors.joining(", "));
    }

    private static String label(DayOfWeek d) { return d.getDisplayName(TextStyle.SHORT, Locale.ENGLISH); }

    private static double dataWeight(Insight in) { return 0.7 + 0.3 * Math.min(1, in.scheduledDays() / 20.0); }

    private static int pct(double r) { return (int) Math.round(r * 100); }

    private static double round(double v) { return Math.round(v * 100) / 100.0; }
}
