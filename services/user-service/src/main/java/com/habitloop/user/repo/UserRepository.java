package com.habitloop.user.repo;

import com.habitloop.user.domain.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Every read except login is scoped by tenantId - the core multi-tenant isolation rule. */
public interface UserRepository extends JpaRepository<User, UUID> {
    Optional<User> findByEmailIgnoreCase(String email);
    boolean existsByEmailIgnoreCase(String email);
    Optional<User> findByTenantIdAndId(UUID tenantId, UUID id);
    List<User> findByTenantIdOrderByDisplayName(UUID tenantId);
}
