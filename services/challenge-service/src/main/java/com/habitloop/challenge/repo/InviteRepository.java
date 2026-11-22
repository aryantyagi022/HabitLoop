package com.habitloop.challenge.repo;

import com.habitloop.challenge.domain.Enums.InviteStatus;
import com.habitloop.challenge.domain.Invite;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface InviteRepository extends JpaRepository<Invite, UUID> {
    List<Invite> findByTenantIdAndEmailAndStatusOrderByCreatedAtDesc(UUID tenantId, String email, InviteStatus status);

    Optional<Invite> findByTenantIdAndId(UUID tenantId, UUID id);

    Optional<Invite> findByChallengeIdAndEmail(UUID challengeId, String email);
}
