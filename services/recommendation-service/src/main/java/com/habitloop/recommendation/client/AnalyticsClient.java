package com.habitloop.recommendation.client;

import com.habitloop.common.client.ForwardAuthInterceptor;
import com.habitloop.common.error.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Reads the caller's analytics. The user's JWT is forwarded, so analytics-service scopes the data to the
 * same tenant and user; this service never sees anyone else's history.
 */
@Component
public class AnalyticsClient {
    private final RestClient client;

    public AnalyticsClient(RestClient.Builder builder, @Value("${habitloop.clients.analytics-url}") String baseUrl) {
        this.client = builder.baseUrl(baseUrl).requestInterceptor(new ForwardAuthInterceptor()).build();
    }

    public List<ActivitySummary> activities(int days) {
        try {
            Summary s = client.get().uri("/api/analytics/summary?days={d}", days).retrieve().body(Summary.class);
            return s == null || s.activities() == null ? List.of() : s.activities();
        } catch (RestClientException e) {
            throw unavailable();
        }
    }

    public Optional<ActivityDetail> detail(String activityId, int days) {
        try {
            ActivityDetail d = client.get().uri("/api/analytics/activities/{id}?days={d}", activityId, days)
                    .exchange((req, res) -> {
                        if (res.getStatusCode().value() == 404) return null;
                        if (res.getStatusCode().isError())
                            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                                    "Analytics returned " + res.getStatusCode().value());
                        return res.bodyTo(ActivityDetail.class);
                    });
            return Optional.ofNullable(d).filter(x -> x.activity() != null);
        } catch (RestClientException e) {
            throw unavailable();
        }
    }

    private static ApiException unavailable() {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Analytics service unavailable");
    }

    public record Summary(List<ActivitySummary> activities) {}

    public record ActivitySummary(String activityId, String name, String frequency, String daysOfWeek,
                                  String preferredTime, boolean active, double completionRate, int totalLogs) {}

    public record WeekdayStat(int scheduled, int done) {}

    public record ActivityDetail(ActivitySummary activity, int scheduledDays, int doneDays, int partialDays,
                                 int missedDays, int[] hourHistogram, Integer bestHour,
                                 Map<String, WeekdayStat> weekdayStats) {}
}
