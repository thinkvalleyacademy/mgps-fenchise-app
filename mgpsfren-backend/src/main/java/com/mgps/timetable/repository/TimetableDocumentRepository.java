package com.mgps.timetable.repository;

import com.mgps.timetable.entity.TimetableDocument;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface TimetableDocumentRepository extends JpaRepository<TimetableDocument, UUID> {
    List<TimetableDocument> findBySchoolIdOrderByCreatedAtDesc(UUID schoolId);
}
