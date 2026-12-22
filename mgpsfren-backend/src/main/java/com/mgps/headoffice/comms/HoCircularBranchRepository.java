package com.mgps.headoffice.comms;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.UUID;

public interface HoCircularBranchRepository extends JpaRepository<HoCircularBranch, UUID> {
    java.util.List<HoCircularBranch> findByCircularId(UUID circularId);
    java.util.List<HoCircularBranch> findBySchoolId(UUID schoolId);
}
