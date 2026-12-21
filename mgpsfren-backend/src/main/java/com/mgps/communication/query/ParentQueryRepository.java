package com.mgps.communication.query;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ParentQueryRepository extends JpaRepository<ParentQuery, UUID> {
    List<ParentQuery> findBySchoolIdOrderByLastMessageAtDesc(UUID schoolId);

    List<ParentQuery> findByParentUserIdOrderByLastMessageAtDesc(UUID parentUserId);

    long countByParentUserIdAndStatusNot(UUID parentUserId, ParentQuery.Status status);
}
