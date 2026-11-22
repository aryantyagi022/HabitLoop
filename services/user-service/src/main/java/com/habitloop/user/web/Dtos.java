package com.habitloop.user.web;

import com.habitloop.user.domain.Tenant;
import com.habitloop.user.domain.User;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

public final class Dtos {
    private Dtos() {}

    /** Provide tenantName to create a new community (you become ADMIN) or tenantJoinCode to join one. */
    public record RegisterRequest(
            @NotBlank @Email String email,
            @NotBlank @Size(min = 8, max = 72) String password,
            @NotBlank @Size(max = 80) String displayName,
            String timezone,
            @Size(max = 120) String tenantName,
            String tenantJoinCode) {}

    public record LoginRequest(@NotBlank @Email String email, @NotBlank String password) {}

    public record UpdateProfileRequest(@NotBlank @Size(max = 80) String displayName, String timezone) {}

    public record UserDto(UUID id, UUID tenantId, String email, String displayName, String role, String timezone,
                          Instant createdAt) {
        public static UserDto of(User u) {
            return new UserDto(u.getId(), u.getTenantId(), u.getEmail(), u.getDisplayName(), u.getRole().name(),
                    u.getTimezone(), u.getCreatedAt());
        }
    }

    public record TenantDto(UUID id, String name, String slug, String joinCode, long memberCount) {
        public static TenantDto of(Tenant t, long members, boolean includeJoinCode) {
            return new TenantDto(t.getId(), t.getName(), t.getSlug(), includeJoinCode ? t.getJoinCode() : null, members);
        }
    }

    public record AuthResponse(String token, String tokenType, long expiresIn, UserDto user, TenantDto tenant) {}
}
