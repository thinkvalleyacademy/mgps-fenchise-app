package com.mgps.billing.repository;

import com.mgps.billing.entity.BranchSubscription;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
import java.util.UUID;

public interface BranchSubscriptionRepository extends JpaRepository<BranchSubscription, UUID> {
    Optional<BranchSubscription> findBySchoolId(UUID schoolId);
}
