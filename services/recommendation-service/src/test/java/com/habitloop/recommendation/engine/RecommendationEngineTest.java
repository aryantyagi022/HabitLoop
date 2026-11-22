package com.habitloop.recommendation.engine;

import com.habitloop.recommendation.domain.RecommendationType;
import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.*;

import static java.time.DayOfWeek.*;
import static org.assertj.core.api.Assertions.assertThat;

class RecommendationEngineTest {

    private static int[] hours(int... pairs) {
        int[] h = new int[24];
        for (int i = 0; i < pairs.length; i += 2) h[pairs[i]] = pairs[i + 1];
        return h;
    }

    private static Map<DayOfWeek, Insight.DayStat> stats(Object... kv) {
        Map<DayOfWeek, Insight.DayStat> m = new EnumMap<>(DayOfWeek.class);
        for (int i = 0; i < kv.length; i += 3) m.put((DayOfWeek) kv[i], new Insight.DayStat((int) kv[i + 1], (int) kv[i + 2]));
        return m;
    }

    private static Insight insight(String freq, Set<DayOfWeek> days, LocalTime pref, int scheduled, int done,
                                   int[] hist, Map<DayOfWeek, Insight.DayStat> ws) {
        return new Insight("a1", "Run", freq, days, pref, scheduled == 0 ? 0 : (double) done / scheduled,
                scheduled, done, hist, ws);
    }

    private static Optional<Suggestion> ofType(List<Suggestion> s, RecommendationType t) {
        return s.stream().filter(x -> x.type() == t).findFirst();
    }

    @Test
    void suggestsTimeShiftWhenCompletionsClusterAwayFromPlannedTime() {
        Insight in = insight("DAILY", EnumSet.allOf(DayOfWeek.class), LocalTime.of(7, 0), 14, 9,
                hours(18, 6, 19, 2, 7, 1), Map.of());

        Suggestion s = ofType(RecommendationEngine.evaluate(in), RecommendationType.TIME_SHIFT).orElseThrow();

        assertThat(s.suggestedTime()).isEqualTo(LocalTime.of(18, 0));
        assertThat(s.suggestedFrequency()).isEqualTo("DAILY");
        assertThat(s.suggestedDays()).isEmpty();
        assertThat(s.confidence()).isBetween(0.4, 0.95);
        assertThat(s.evidence()).containsEntry("bestHour", 18).containsEntry("completionsAtCurrentHour", 1);
    }

    @Test
    void noTimeShiftWhenAlreadyAtBestHourOrTooScattered() {
        Insight same = insight("DAILY", EnumSet.allOf(DayOfWeek.class), LocalTime.of(18, 30), 14, 12,
                hours(18, 8, 7, 2), Map.of());
        Insight scattered = insight("DAILY", EnumSet.allOf(DayOfWeek.class), LocalTime.of(7, 0), 14, 12,
                hours(6, 2, 9, 2, 12, 2, 18, 2, 21, 2), Map.of());
        Insight sparse = insight("DAILY", EnumSet.allOf(DayOfWeek.class), LocalTime.of(7, 0), 14, 12,
                hours(18, 2), Map.of());

        assertThat(RecommendationEngine.timeShift(same)).isEmpty();
        assertThat(RecommendationEngine.timeShift(scattered)).isEmpty();
        assertThat(RecommendationEngine.timeShift(sparse)).isEmpty();
    }

    @Test
    void coldStartProducesNothing() {
        Insight in = insight("DAILY", EnumSet.allOf(DayOfWeek.class), LocalTime.of(7, 0), 3, 0,
                hours(18, 3), Map.of());
        assertThat(RecommendationEngine.evaluate(in)).isEmpty();
    }

    @Test
    void dropsConsistentlyMissedWeekdaysWhenCompletionIsLow() {
        Set<DayOfWeek> days = EnumSet.of(MONDAY, WEDNESDAY, FRIDAY, SATURDAY);
        Insight in = insight("WEEKLY", days, LocalTime.of(7, 0), 16, 7, new int[24],
                stats(MONDAY, 4, 3, WEDNESDAY, 4, 3, FRIDAY, 4, 0, SATURDAY, 4, 1));

        Suggestion s = ofType(RecommendationEngine.evaluate(in), RecommendationType.FREQUENCY_ADJUST).orElseThrow();

        assertThat(s.suggestedFrequency()).isEqualTo("WEEKLY");
        assertThat(s.suggestedDays()).containsExactly(MONDAY, WEDNESDAY);
        assertThat(s.suggestedTime()).isEqualTo(LocalTime.of(7, 0));
        assertThat(s.rationale()).contains("Fri (0/4)").contains("Sat (1/4)");
    }

    @Test
    void uniformlyLowDailyHabitBecomesWeeklyOnStrongestDays() {
        Map<DayOfWeek, Insight.DayStat> ws = stats(MONDAY, 2, 1, TUESDAY, 2, 1, WEDNESDAY, 2, 1, THURSDAY, 2, 1,
                FRIDAY, 2, 0, SATURDAY, 2, 1, SUNDAY, 2, 0);
        Insight in = insight("DAILY", EnumSet.allOf(DayOfWeek.class), null, 14, 5, hours(20, 4), ws);

        Suggestion s = ofType(RecommendationEngine.evaluate(in), RecommendationType.FREQUENCY_ADJUST).orElseThrow();

        assertThat(s.suggestedFrequency()).isEqualTo("WEEKLY");
        // Fri and Sun (0/2) are below the weak threshold and get dropped; 5 strong days remain.
        assertThat(s.suggestedDays()).containsExactly(MONDAY, TUESDAY, WEDNESDAY, THURSDAY, SATURDAY);
        // No planned time: fall back to the hour the user usually completes it.
        assertThat(s.suggestedTime()).isEqualTo(LocalTime.of(20, 0));
    }

    @Test
    void uniformlyLowWithoutWeakDaysTrimsToAchievableTarget() {
        Set<DayOfWeek> days = EnumSet.of(MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY);
        Map<DayOfWeek, Insight.DayStat> ws = stats(MONDAY, 3, 2, TUESDAY, 3, 1, WEDNESDAY, 3, 2, THURSDAY, 3, 1,
                FRIDAY, 3, 1);
        Insight in = insight("WEEKLY", days, LocalTime.of(6, 0), 15, 7, new int[24], ws);

        Suggestion s = RecommendationEngine.frequency(in).orElseThrow();

        // ceil(5 * 0.47) + 1 = 4 days: Mon, Wed (2/3), then Tue, Thu win the 1/3 tie by day order
        assertThat(s.suggestedDays()).containsExactly(MONDAY, TUESDAY, WEDNESDAY, THURSDAY);
    }

    @Test
    void addsWellSpacedDayWhenOverAchieving() {
        Set<DayOfWeek> days = EnumSet.of(MONDAY, WEDNESDAY, FRIDAY);
        Insight in = insight("WEEKLY", days, LocalTime.of(7, 0), 12, 12, new int[24], Map.of());

        Suggestion s = RecommendationEngine.frequency(in).orElseThrow();

        assertThat(s.suggestedDays()).containsExactly(MONDAY, WEDNESDAY, FRIDAY, SUNDAY);
        assertThat(s.title()).contains("Add Sun");
    }

    @Test
    void middlingCompletionLeavesFrequencyAlone() {
        Insight in = insight("WEEKLY", EnumSet.of(MONDAY, WEDNESDAY, FRIDAY), LocalTime.of(7, 0), 12, 8,
                new int[24], Map.of());
        assertThat(RecommendationEngine.frequency(in)).isEmpty();
    }
}
