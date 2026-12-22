package com.mgps.headoffice.comms;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.UUID;

public interface HoCircularRepository extends JpaRepository<HoCircular, UUID> {}
