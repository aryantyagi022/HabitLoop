package com.habitloop.user.service;

import com.habitloop.common.error.ApiException;
import com.habitloop.common.security.JwtService;
import com.habitloop.user.domain.Role;
import com.habitloop.user.domain.Tenant;
import com.habitloop.user.domain.User;
import com.habitloop.user.repo.TenantRepository;
import com.habitloop.user.repo.UserRepository;
import com.habitloop.user.web.Dtos.*;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.ZoneId;
import java.util.Locale;

@Service
public class AuthService {
    private static final Logger log = LoggerFactory.getLogger(AuthService.class);
    private static final String CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserRepository users;
    private final TenantRepository tenants;
    private final PasswordEncoder encoder;
    private final JwtService jwt;
    private final MeterRegistry registry;

    public AuthService(UserRepository users, TenantRepository tenants, PasswordEncoder encoder, JwtService jwt,
                       MeterRegistry registry) {
        this.users = users;
        this.tenants = tenants;
        this.encoder = encoder;
        this.jwt = jwt;
        this.registry = registry;
    }

    @Transactional
    public AuthResponse register(RegisterRequest req) {
        String email = req.email().trim().toLowerCase(Locale.ROOT);
        if (users.existsByEmailIgnoreCase(email)) {
            throw ApiException.conflict("Email already registered");
        }
        String timezone = validTimezone(req.timezone());

        Tenant tenant;
        Role role;
        if (req.tenantJoinCode() != null && !req.tenantJoinCode().isBlank()) {
            tenant = tenants.findByJoinCodeIgnoreCase(req.tenantJoinCode().trim())
                    .orElseThrow(() -> ApiException.badRequest("Unknown community join code"));
            role = Role.MEMBER;
        } else {
            String name = req.tenantName() == null || req.tenantName().isBlank()
                    ? req.displayName() + "'s community" : req.tenantName().trim();
            tenant = tenants.save(new Tenant(name, uniqueSlug(name), newJoinCode()));
            role = Role.ADMIN;
        }

        User user = users.save(new User(tenant.getId(), email, encoder.encode(req.password()),
                req.displayName().trim(), role, timezone));
        log.info("USER_REGISTERED userId={} tenantId={} role={}", user.getId(), tenant.getId(), role);
        registry.counter("habitloop.users.registered").increment();
        return response(user, tenant);
    }

    @Transactional(readOnly = true)
    public AuthResponse login(LoginRequest req) {
        User user = users.findByEmailIgnoreCase(req.email().trim())
                .filter(u -> encoder.matches(req.password(), u.getPasswordHash()))
                .orElseThrow(() -> {
                    log.warn("AUTH_FAILURE reason=bad_credentials");
                    registry.counter("habitloop.auth.failures", "reason", "bad_credentials").increment();
                    return new ApiException(HttpStatus.UNAUTHORIZED, "Invalid email or password");
                });
        Tenant tenant = tenants.findById(user.getTenantId()).orElseThrow();
        return response(user, tenant);
    }

    private AuthResponse response(User user, Tenant tenant) {
        String token = jwt.issue(user.getId(), tenant.getId(), user.getEmail(), user.getDisplayName(),
                user.getRole().name());
        long members = users.findByTenantIdOrderByDisplayName(tenant.getId()).size();
        return new AuthResponse(token, "Bearer", jwt.ttlSeconds(), UserDto.of(user),
                TenantDto.of(tenant, members, user.getRole() == Role.ADMIN));
    }

    static String validTimezone(String tz) {
        if (tz == null || tz.isBlank()) return "UTC";
        try {
            return ZoneId.of(tz.trim()).getId();
        } catch (Exception e) {
            throw ApiException.badRequest("Unknown timezone: " + tz);
        }
    }

    private String uniqueSlug(String name) {
        String base = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
        if (base.isBlank()) base = "community";
        String slug = base;
        for (int i = 2; tenants.existsBySlug(slug); i++) slug = base + "-" + i;
        return slug;
    }

    private static String newJoinCode() {
        StringBuilder sb = new StringBuilder(8);
        for (int i = 0; i < 8; i++) sb.append(CODE_ALPHABET.charAt(RANDOM.nextInt(CODE_ALPHABET.length())));
        return sb.toString();
    }
}
