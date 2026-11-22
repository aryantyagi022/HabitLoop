package com.habitloop.challenge.repo;

import com.habitloop.challenge.domain.Challenge;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ChallengeRepository extends JpaRepository<Challenge, UUID> {
    Optional<Challenge> findByTenantIdAndId(UUID tenantId, UUID id);

    /** Everything the caller may see: public challenges in the tenant, plus private ones they belong to or are invited to. */
    @Query("""
            select c from Challenge c where c.tenantId = :tenant and (
              c.visibility = com.habitloop.challenge.domain.Enums.Visibility.PUBLIC
              or exists (select 1 from Participant p where p.challengeId = c.id and p.userId = :user)
              or exists (select 1 from Invite i where i.challengeId = c.id and i.email = :email
                         and i.status = com.habitloop.challenge.domain.Enums.InviteStatus.PENDING))
            order by c.startDate desc""")
    List<Challenge> findVisible(@Param("tenant") UUID tenant, @Param("user") UUID user, @Param("email") String email);

    @Query("""
            select c from Challenge c where c.tenantId = :tenant
              and exists (select 1 from Participant p where p.challengeId = c.id and p.userId = :user)
            order by c.startDate desc""")
    List<Challenge> findJoined(@Param("tenant") UUID tenant, @Param("user") UUID user);
}
