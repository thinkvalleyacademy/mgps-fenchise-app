package com.mgps.headoffice.comms;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.UUID;

public interface HoTicketMessageRepository extends JpaRepository<HoTicketMessage, UUID> {
    java.util.List<HoTicketMessage> findByTicketIdOrderByCreatedAtAsc(UUID ticketId);
    java.util.List<HoTicketMessage> findByTicketIdIn(java.util.Collection<UUID> ticketIds);
}
