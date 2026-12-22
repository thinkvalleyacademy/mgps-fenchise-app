package com.mgps.enquiry.repository;

import com.mgps.enquiry.entity.EnquiryEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface EnquiryEventRepository extends JpaRepository<EnquiryEvent, UUID> {
    List<EnquiryEvent> findByEnquiryIdOrderByAtDesc(UUID enquiryId);
    void deleteByEnquiryId(UUID enquiryId);
}
