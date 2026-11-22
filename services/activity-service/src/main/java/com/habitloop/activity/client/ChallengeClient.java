package com.habitloop.activity.client;

import com.habitloop.common.client.ForwardAuthInterceptor;
import com.habitloop.common.error.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.UUID;

/**
 * Synchronous call to challenge-service to verify the caller may link a habit to a challenge.
 * The caller's JWT is forwarded, so challenge-service applies its own tenant + membership checks.
 */
@Component
public class ChallengeClient {
    private final RestClient client;

    public ChallengeClient(RestClient.Builder builder, @Value("${habitloop.clients.challenge-url}") String baseUrl) {
        this.client = builder.baseUrl(baseUrl).requestInterceptor(new ForwardAuthInterceptor()).build();
    }

    public void assertAccessible(UUID challengeId) {
        try {
            client.get().uri("/api/challenges/{id}", challengeId).retrieve()
                    .onStatus(HttpStatusCode::is4xxClientError, (req, res) -> {
                        throw ApiException.badRequest("Challenge " + challengeId + " is not accessible");
                    })
                    .toBodilessEntity();
        } catch (RestClientException e) {
            throw new ApiException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,
                    "Challenge service unavailable");
        }
    }
}
