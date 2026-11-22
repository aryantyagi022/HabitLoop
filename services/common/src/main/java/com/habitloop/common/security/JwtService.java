package com.habitloop.common.security;

import com.habitloop.common.HabitLoopProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;
import java.util.UUID;

/**
 * Issues (user-service only) and validates (all services) HS256 JWTs.
 * Trade-off: a shared symmetric secret is simple; RS256 + JWKS would let services verify without
 * holding a signing secret. The secret lives in AWS Secrets Manager, never in code or images.
 */
public class JwtService {
    private final SecretKey key;
    private final HabitLoopProperties.Security props;

    public JwtService(HabitLoopProperties properties) {
        this.props = properties.getSecurity();
        String secret = props.getJwtSecret();
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("habitloop.security.jwt-secret must be at least 32 bytes");
        }
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
    }

    public String issue(UUID userId, UUID tenantId, String email, String displayName, String role) {
        Instant now = Instant.now();
        return Jwts.builder()
                .issuer(props.getJwtIssuer())
                .subject(userId.toString())
                .claim("tenantId", tenantId.toString())
                .claim("email", email)
                .claim("name", displayName)
                .claim("role", role)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(props.getJwtTtl())))
                .signWith(key)
                .compact();
    }

    public Optional<AuthUser> parse(String token) {
        try {
            Claims c = Jwts.parser().verifyWith(key).requireIssuer(props.getJwtIssuer()).build()
                    .parseSignedClaims(token).getPayload();
            return Optional.of(new AuthUser(
                    UUID.fromString(c.getSubject()),
                    UUID.fromString(c.get("tenantId", String.class)),
                    c.get("email", String.class),
                    c.get("name", String.class),
                    c.get("role", String.class),
                    token));
        } catch (JwtException | IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    public long ttlSeconds() {
        return props.getJwtTtl().toSeconds();
    }
}
