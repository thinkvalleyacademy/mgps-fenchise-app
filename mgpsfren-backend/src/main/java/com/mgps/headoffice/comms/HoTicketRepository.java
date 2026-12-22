package com.mgps.headoffice.comms;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.UUID;

public interface HoTicketRepository extends JpaRepository<HoTicket, UUID> {}
