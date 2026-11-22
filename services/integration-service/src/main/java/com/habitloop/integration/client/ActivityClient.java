package com.habitloop.integration.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.habitloop.common.client.ForwardAuthInterceptor;
import com.habitloop.common.error.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.UUID;

/**
 * Verifies a habit belongs to the caller before it is linked to a partner metric.
 * The caller's JWT is forwarded, so activity-service enforces tenant + ownership itself.
 */
@Component
public class ActivityClient {
    private final RestClient client;

    public ActivityClient(RestClient.Builder builder, @Value("${habitloop.clients.activity-url}") String baseUrl) {
        this.client = builder.baseUrl(baseUrl).requestInterceptor(new ForwardAuthInterceptor()).build();
    }

    /** Returns the activity name; 400 if the caller does not own it. */
    public String requireOwnedActivity(UUID activityId) {
        try {
            JsonNode body = client.get().uri("/api/activities/{id}", activityId).retrieve()
                    .onStatus(HttpStatusCode::is4xxClientError, (req, res) -> {
                        throw ApiException.badRequest("Activity " + activityId + " not found");
                    })
                    .body(JsonNode.class);
            return body == null ? null : body.path("name").asText(null);
        } catch (RestClientException e) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Activity service unavailable");
        }
    }
}
