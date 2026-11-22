package com.habitloop.analytics.domain;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Pure streak / completion logic. Only scheduled days count: a Mon/Wed/Fri habit is not broken on Tuesday.
 * Rules:
 *  - a scheduled past day without a log is an inferred MISSED day
 *  - today never breaks a streak unless explicitly logged MISSED (the day is still in progress)
 *  - PARTIAL does not extend a streak, and breaks it on past days
 */
public final class StatsCalculator {
    private StatsCalculator() {
    }

    public static ActivityStats compute(ActivityMeta meta, Collection<DayRecord> days, LocalDate today, int windowDays) {
        TreeMap<LocalDate, DayRecord> byDate = new TreeMap<>();
        days.forEach(d -> byDate.put(d.date(), d));

        LocalDate start = meta.createdDate() != null ? meta.createdDate() : today;
        if (!byDate.isEmpty() && byDate.firstKey().isBefore(start)) {
            start = byDate.firstKey();
        }

        int current = currentStreak(meta, byDate, start, today);
        int longest = Math.max(current, longestStreak(meta, byDate, start, today));

        LocalDate windowStart = today.minusDays(windowDays - 1L);
        int scheduled = 0, done = 0, partial = 0, missed = 0;
        List<ActivityStats.SeriesPoint> series = new ArrayList<>();
        for (LocalDate d = windowStart; !d.isAfter(today); d = d.plusDays(1)) {
            DayRecord r = byDate.get(d);
            ActivityStats.SeriesPoint p = point(meta, r, d, start, today);
            series.add(p);
            boolean counts = meta.isScheduledOn(d) && !d.isBefore(start) && (d.isBefore(today) || r != null);
            if (counts) {
                scheduled++;
                switch (p.status()) {
                    case "DONE" -> done++;
                    case "PARTIAL" -> partial++;
                    case "MISSED" -> missed++;
                    default -> { }
                }
            }
        }

        int[] hours = new int[24];
        Map<String, int[]> weekday = new LinkedHashMap<>();
        for (DayOfWeek w : DayOfWeek.values()) {
            weekday.put(w.name(), new int[2]);
        }
        for (DayRecord r : byDate.values()) {
            if (r.done() && r.hour() != null && r.hour() >= 0 && r.hour() < 24) {
                hours[r.hour()]++;
            }
        }
        for (LocalDate d = start; !d.isAfter(today); d = d.plusDays(1)) {
            DayRecord r = byDate.get(d);
            if (meta.isScheduledOn(d) && (d.isBefore(today) || r != null)) {
                int[] s = weekday.get(d.getDayOfWeek().name());
                s[0]++;
                if (r != null && r.done()) {
                    s[1]++;
                }
            }
        }
        Map<String, ActivityStats.WeekdayStat> weekdayStats = new LinkedHashMap<>();
        weekday.forEach((k, v) -> weekdayStats.put(k, new ActivityStats.WeekdayStat(v[0], v[1])));

        Integer bestHour = null;
        for (int h = 0; h < 24; h++) {
            if (hours[h] > 0 && (bestHour == null || hours[h] > hours[bestHour])) {
                bestHour = h;
            }
        }

        return new ActivityStats(current, longest,
                scheduled == 0 ? 0 : round((double) done / scheduled),
                scheduled, done, partial, missed, byDate.size(),
                point(meta, byDate.get(today), today, start, today).status(),
                byDate.isEmpty() ? null : byDate.lastKey(),
                hours, bestHour, weekdayStats, series);
    }

    private static ActivityStats.SeriesPoint point(ActivityMeta meta, DayRecord r, LocalDate d, LocalDate start, LocalDate today) {
        if (r != null) {
            return new ActivityStats.SeriesPoint(d, r.status(), false, r.value(), r.hour());
        }
        String status;
        if (d.isBefore(start)) {
            status = "NOT_STARTED";
        } else if (!meta.isScheduledOn(d)) {
            status = "NOT_SCHEDULED";
        } else if (d.isBefore(today)) {
            status = "MISSED";
        } else {
            status = "PENDING";
        }
        return new ActivityStats.SeriesPoint(d, status, true, null, null);
    }

    private static int currentStreak(ActivityMeta meta, Map<LocalDate, DayRecord> byDate, LocalDate start, LocalDate today) {
        int streak = 0;
        DayRecord todayRec = byDate.get(today);
        if (meta.isScheduledOn(today) && todayRec != null) {
            if (todayRec.done()) {
                streak++;
            } else if ("MISSED".equals(todayRec.status())) {
                return 0;
            }
        }
        for (LocalDate d = today.minusDays(1); !d.isBefore(start); d = d.minusDays(1)) {
            if (!meta.isScheduledOn(d)) {
                continue;
            }
            DayRecord r = byDate.get(d);
            if (r != null && r.done()) {
                streak++;
            } else {
                break;
            }
        }
        return streak;
    }

    private static int longestStreak(ActivityMeta meta, Map<LocalDate, DayRecord> byDate, LocalDate start, LocalDate today) {
        int best = 0, run = 0;
        for (LocalDate d = start; !d.isAfter(today); d = d.plusDays(1)) {
            if (!meta.isScheduledOn(d)) {
                continue;
            }
            DayRecord r = byDate.get(d);
            if (r != null && r.done()) {
                best = Math.max(best, ++run);
            } else if (d.isBefore(today)) {
                run = 0;
            }
        }
        return best;
    }

    private static double round(double v) {
        return Math.round(v * 1000) / 1000.0;
    }
}
