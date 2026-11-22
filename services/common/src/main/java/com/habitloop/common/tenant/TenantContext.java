package com.habitloop.common.tenant;

import com.habitloop.common.error.ApiException;
import org.springframework.http.HttpStatus;

import java.util.UUID;

/**
 * Holds the tenant of the current request (populated from the JWT "tenantId" claim).
 * Every repository query for tenant-owned data must be scoped with {@link #require()}.
 */
public final class TenantContext {
    private static final ThreadLocal<UUID> CURRENT = new ThreadLocal<>();

    private TenantContext() {}

    public static void set(UUID tenantId) { CURRENT.set(tenantId); }
    public static UUID get() { return CURRENT.get(); }
    public static void clear() { CURRENT.remove(); }

    public static UUID require() {
        UUID id = CURRENT.get();
        if (id == null) {
            throw new ApiException(HttpStatus.FORBIDDEN, "No tenant bound to the current request");
        }
        return id;
    }
}
