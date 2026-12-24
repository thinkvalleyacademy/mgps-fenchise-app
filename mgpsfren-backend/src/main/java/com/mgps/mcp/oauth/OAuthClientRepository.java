package com.mgps.mcp.oauth;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OAuthClientRepository extends JpaRepository<OAuthClient, String> {

    /** Apps that registered but nobody ever allowed: removed after a week. */
    @Modifying
    @Transactional
    @Query("delete from OAuthClient c where c.createdAt < :before and not exists "
        + "(select 1 from OAuthConnection k where k.clientId = c.id)")
    int deleteUnused(@Param("before") LocalDateTime before);
}
