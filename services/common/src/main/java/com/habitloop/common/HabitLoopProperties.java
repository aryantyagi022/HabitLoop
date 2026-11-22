package com.habitloop.common;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Central, externalised configuration for every HabitLoop service.
 * Values come from application.yml + environment variables (ECS task definition / docker-compose),
 * secrets (jwt secret, db password) are injected as env vars from AWS Secrets Manager.
 */
@ConfigurationProperties(prefix = "habitloop")
public class HabitLoopProperties {

    private final Security security = new Security();
    private final Aws aws = new Aws();
    private final Events events = new Events();

    public Security getSecurity() { return security; }
    public Aws getAws() { return aws; }
    public Events getEvents() { return events; }

    public static class Security {
        /** HMAC secret (>= 32 bytes) shared by all services to validate JWTs. */
        private String jwtSecret;
        private String jwtIssuer = "habitloop-user-service";
        private Duration jwtTtl = Duration.ofHours(12);
        /** Extra ant-style paths that do not require authentication. */
        private List<String> publicPaths = new ArrayList<>();

        public String getJwtSecret() { return jwtSecret; }
        public void setJwtSecret(String jwtSecret) { this.jwtSecret = jwtSecret; }
        public String getJwtIssuer() { return jwtIssuer; }
        public void setJwtIssuer(String jwtIssuer) { this.jwtIssuer = jwtIssuer; }
        public Duration getJwtTtl() { return jwtTtl; }
        public void setJwtTtl(Duration jwtTtl) { this.jwtTtl = jwtTtl; }
        public List<String> getPublicPaths() { return publicPaths; }
        public void setPublicPaths(List<String> publicPaths) { this.publicPaths = publicPaths; }
    }

    public static class Aws {
        private String region = "us-east-1";
        /** Optional endpoint override, e.g. http://localstack:4566 for local development. */
        private String endpoint;

        public String getRegion() { return region; }
        public void setRegion(String region) { this.region = region; }
        public String getEndpoint() { return endpoint; }
        public void setEndpoint(String endpoint) { this.endpoint = endpoint; }
    }

    public static class Events {
        private boolean enabled = true;
        private String busName = "habitloop-bus";
        /** EventBridge "source" attribute, e.g. habitloop.activity */
        private String source;

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public String getBusName() { return busName; }
        public void setBusName(String busName) { this.busName = busName; }
        public String getSource() { return source; }
        public void setSource(String source) { this.source = source; }
    }
}
