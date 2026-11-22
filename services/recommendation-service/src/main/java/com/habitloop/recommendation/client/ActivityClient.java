package com.habitloop.recommendation.client;

import com.habitloop.common.client.ForwardAuthInterceptor;
import com.habitloop.common.error.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.nio.charset.StandardCharsets;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

/**
 * Applies an accepted recommendation. activity-service stays the owner of schedules; we only call its
 * public API (with the user's JWT) instead of writing to its tables.
 */
@Component
public class ActivityClient {
    private final RestClient client;

    public ActivityClient(RestClient.Builder builder, @Value("${habitloop.clients.activity-url}") String baseUrl) {
        this.client = builder.baseUrl(baseUrl).requestInterceptor(new ForwardAuthInterceptor()).build();
    }

    public void updateSchedule(UUID activityId, String frequency, List<DayOfWeek> days, LocalTime time) {
        try {
            client.put().uri("/api/activities/{id}/schedule", activityId)
                    .body(new ScheduleRequest(frequency, days, time))
                    .retrieve()
                    .onStatus(HttpStatusCode::is4xxClientError, (req, res) -> {
                        String body = new String(res.getBody().readAllBytes(), StandardCharsets.UTF_8);
                        throw new ApiException(HttpStatus.CONFLICT,
                                "Activity service rejected the schedule change: " + body);
                    })
                    .toBodilessEntity();
        } catch (RestClientException e) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Activity service unavailable");
        }
    }

    record ScheduleRequest(String frequency, List<DayOfWeek> daysOfWeek, LocalTime preferredTime) {}
}
