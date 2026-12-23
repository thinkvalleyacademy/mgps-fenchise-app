package com.mgps.ai;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public interface AiUsageRepository extends JpaRepository<AiUsage, UUID> {

    /** Questions that reached the agent (refused-by-cap ones don't count against the cap). */
    long countByUserIdAndCreatedAtGreaterThanEqualAndStatusNot(UUID userId, LocalDateTime since, AiUsage.Status status);

    long countByCreatedAtGreaterThanEqualAndStatusNot(LocalDateTime since, AiUsage.Status status);

    default long countAskedBy(UUID userId, LocalDateTime since) {
        return countByUserIdAndCreatedAtGreaterThanEqualAndStatusNot(userId, since, AiUsage.Status.CAPPED);
    }

    default long countAsked(LocalDateTime since) {
        return countByCreatedAtGreaterThanEqualAndStatusNot(since, AiUsage.Status.CAPPED);
    }

    List<AiUsage> findByCreatedAtGreaterThanEqual(LocalDateTime since);
}
