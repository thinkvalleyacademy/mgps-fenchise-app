package com.mgps.branchaccess;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.UUID;

public interface BranchGrantRepository extends JpaRepository<BranchGrant, UUID> {
    List<BranchGrant> findByUserId(UUID userId);
}
