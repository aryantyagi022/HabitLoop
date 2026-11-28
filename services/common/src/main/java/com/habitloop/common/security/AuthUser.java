package com.habitloop.common.security;

import java.util.UUID;

public record AuthUser(UUID userId, UUID tenantId, String email, String displayName, String role, String token) {
}
