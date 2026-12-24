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

public interface OAuthGrantRepository extends JpaRepository<OAuthGrant, UUID> {

    Optional<OAuthGrant> findByTokenHash(String tokenHash);

    @Modifying
    @Transactional
    @Query("delete from OAuthGrant g where g.expiresAt < :before")
    int deleteExpired(@Param("before") LocalDateTime before);

    @Modifying
    @Transactional
    @Query("delete from OAuthGrant g where g.connectionId = :connectionId")
    int deleteForConnection(@Param("connectionId") UUID connectionId);
}
