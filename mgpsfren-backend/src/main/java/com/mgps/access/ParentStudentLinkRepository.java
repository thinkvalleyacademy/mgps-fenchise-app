package com.mgps.access;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ParentStudentLinkRepository extends JpaRepository<ParentStudentLink, UUID> {
    List<ParentStudentLink> findByParentUserId(UUID parentUserId);
    List<ParentStudentLink> findByStudentId(UUID studentId);
    List<ParentStudentLink> findByStudentIdIn(java.util.Collection<UUID> studentIds);
    void deleteByParentUserId(UUID parentUserId);
}
