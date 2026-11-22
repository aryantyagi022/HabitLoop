package com.habitloop.analytics.events;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.habitloop.analytics.repo.AnalyticsRepository;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AnalyticsEventHandlerTest {
    private final AnalyticsRepository repo = mock(AnalyticsRepository.class);
    private final Clock clock = Clock.fixed(Instant.parse("2025-03-10T12:00:00Z"), ZoneOffset.UTC);
    private final AnalyticsEventHandler handler = new AnalyticsEventHandler(repo, clock);
    private final ObjectMapper mapper = new ObjectMapper();

    private ObjectNode logged(String eventId, String status) {
        ObjectNode env = mapper.createObjectNode();
        env.put("eventId", eventId).put("tenantId", "t1").put("occurredAt", "2025-03-10T08:00:00.123Z");
        ObjectNode d = env.putObject("data");
        d.put("activityId", "a1").put("activityName", "Run").put("userId", "u1").put("tenantId", "t1")
                .put("challengeId", "c1").put("frequency", "DAILY").put("preferredTime", "07:00")
                .put("timezone", "UTC").put("createdDate", "2025-03-03").put("active", true)
                .put("date", "2025-03-10").put("status", status).put("hour", 8).put("weekday", "MONDAY").put("source", "MANUAL");
        return env;
    }

    @Test
    void duplicateEventIsSkipped() {
        when(repo.isProcessed("e1")).thenReturn(true);
        handler.handle("ActivityLogged", logged("e1", "DONE"));
        verify(repo, never()).upsertDay(any(), any(), any(), any(), anyLong());
    }

    @Test
    void loggedEventUpsertsDayAdjustsCohortUpdatesLeaderboardAndMarksProcessed() {
        when(repo.upsertDay(eq("t1"), eq("u1"), any(), eq("MONDAY"), eq(Instant.parse("2025-03-10T08:00:00.123Z").toEpochMilli())))
                .thenReturn(new AnalyticsRepository.UpsertResult(true, "PARTIAL"));
        when(repo.listDays("t1", "u1", "a1")).thenReturn(List.of(
                new com.habitloop.analytics.domain.DayRecord("a1", LocalDate.of(2025, 3, 10), "DONE", null, 8, "MANUAL")));

        handler.handle("ActivityLogged", logged("e2", "DONE"));

        verify(repo).adjustCohort("t1", "2025-W10", Map.of("partial", -1, "done", 1));
        verify(repo).putChallengeProgress(eq("t1"), eq("c1"), eq("u1"), eq("a1"), eq("Run"), eq(1), eq(1), eq(1), anyDouble(), any());
        verify(repo).markProcessed("e2");
    }

    @Test
    void staleEventDoesNotTouchCountersButIsStillAcknowledged() {
        when(repo.upsertDay(any(), any(), any(), any(), anyLong())).thenReturn(new AnalyticsRepository.UpsertResult(false, null));
        handler.handle("ActivityLogged", logged("e3", "MISSED"));
        verify(repo, never()).adjustCohort(any(), any(), any());
        verify(repo).markProcessed("e3");
    }

    @Test
    void statusDeltaIsZeroWhenUnchanged() {
        assertTrue(AnalyticsEventHandler.statusDelta("DONE", "DONE").isEmpty());
        assertEquals(Map.of("done", 1), AnalyticsEventHandler.statusDelta(null, "DONE"));
    }
}
