package com.mgps.ai;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public interface AiUsageRepository extends JpaRepository<AiUsage, UUID> {

    /** Questions that reached the agent (refused-by-cap ones don't count against the cap). */
    @Query("select count(u) from AiUsage u where u.userId = :userId and u.createdAt >= :since and u.status <> com.mgps.ai.AiUsage.Status.CAPPED")
    long countAskedBy(@Param("userId") UUID userId, @Param("since") LocalDateTime since);

    @Query("select count(u) from AiUsage u where u.createdAt >= :since and u.status <> com.mgps.ai.AiUsage.Status.CAPPED")
    long countAsked(@Param("since") LocalDateTime since);

    List<AiUsage> findByCreatedAtGreaterThanEqual(LocalDateTime since);
}
