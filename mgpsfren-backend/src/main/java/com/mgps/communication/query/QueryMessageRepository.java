package com.mgps.communication.query;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface QueryMessageRepository extends JpaRepository<QueryMessage, UUID> {
    List<QueryMessage> findByQueryIdOrderByCreatedAtAsc(UUID queryId);

    List<QueryMessage> findByQueryIdInOrderByCreatedAtAsc(Collection<UUID> queryIds);
}
