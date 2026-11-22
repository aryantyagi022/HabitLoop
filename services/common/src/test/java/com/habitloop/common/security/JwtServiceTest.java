package com.habitloop.common.security;

import com.habitloop.common.HabitLoopProperties;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private JwtService service(String secret) {
        HabitLoopProperties p = new HabitLoopProperties();
        p.getSecurity().setJwtSecret(secret);
        return new JwtService(p);
    }

    @Test
    void issuedTokenRoundTripsClaims() {
        JwtService jwt = service("0123456789abcdef0123456789abcdef");
        UUID user = UUID.randomUUID();
        UUID tenant = UUID.randomUUID();
        String token = jwt.issue(user, tenant, "a@b.com", "Ann", "ADMIN");

        AuthUser parsed = jwt.parse(token).orElseThrow();
        assertThat(parsed.userId()).isEqualTo(user);
        assertThat(parsed.tenantId()).isEqualTo(tenant);
        assertThat(parsed.role()).isEqualTo("ADMIN");
    }

    @Test
    void tokenSignedWithOtherSecretIsRejected() {
        String token = service("0123456789abcdef0123456789abcdef")
                .issue(UUID.randomUUID(), UUID.randomUUID(), "a@b.com", "A", "MEMBER");
        assertThat(service("ffffffffffffffffffffffffffffffff").parse(token)).isEmpty();
    }

    @Test
    void shortSecretFailsFast() {
        assertThatThrownBy(() -> service("short")).isInstanceOf(IllegalStateException.class);
    }
}
