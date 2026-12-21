package com.mgps.dailylife;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface SchoolOptionsRepository extends JpaRepository<SchoolOptions, UUID> {
}
