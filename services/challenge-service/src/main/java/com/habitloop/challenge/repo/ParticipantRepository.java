package com.habitloop.challenge.repo;

import com.habitloop.challenge.domain.Participant;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ParticipantRepository extends JpaRepository<Participant, Participant.Key> {
    Optional<Participant> findByChallengeIdAndUserId(UUID challengeId, UUID userId);

    List<Participant> findByChallengeIdOrderByJoinedAt(UUID challengeId);

    long countByChallengeId(UUID challengeId);
}
