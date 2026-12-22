package com.mgps.enquiry.repository;

import com.mgps.enquiry.entity.Enquiry;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

@Repository
public interface EnquiryRepository extends JpaRepository<Enquiry, UUID> {

    List<Enquiry> findAllByOrderByCreatedAtDesc();

    List<Enquiry> findBySchoolIdInOrderByCreatedAtDesc(Collection<UUID> schoolIds);

    /** Earlier enquiries from the same number, matched on its last ten digits. */
    @Query(value = "select * from enquiries where id <> :id and created_at >= :since and right(regexp_replace(mobile_number, '[^0-9]', '', 'g'), 10) = :digits order by created_at desc", nativeQuery = true)
    List<Enquiry> sameNumber(@Param("id") UUID id, @Param("digits") String digits, @Param("since") LocalDateTime since);

    @Query("select e from Enquiry e where e.schoolId is not null and (e.status is null or e.status not in ('ADMITTED','CLOSED'))")
    List<Enquiry> openRouted();
}
