package com.mgps.staff.record;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface StaffDetailsRepository extends JpaRepository<StaffDetails, UUID> {
}
