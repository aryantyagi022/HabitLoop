package com.habitloop.challenge.repo;

import com.habitloop.challenge.domain.FeedItem;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface FeedItemRepository extends JpaRepository<FeedItem, UUID> {
    List<FeedItem> findByChallengeIdOrderByCreatedAtDesc(UUID challengeId, Pageable page);
}
