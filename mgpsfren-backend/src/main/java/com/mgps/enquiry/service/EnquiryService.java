package com.mgps.enquiry.service;

import com.mgps.enquiry.dto.EnquiryDTO;
import com.mgps.enquiry.dto.EnquiryRequestDTO;
import com.mgps.enquiry.entity.Enquiry;
import com.mgps.enquiry.repository.EnquiryRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class EnquiryService {
    /** Every delete lands in the audit log (who, what, when). Optional so plain unit tests can build the service. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.mgps.audit.ActivityLogService auditLog;

    private void auditDelete(java.util.UUID schoolId, String action, String entityType, java.util.UUID id, java.util.Map<String, ?> details) {
        if (auditLog == null) return;
        try {
            auditLog.recordByCurrentUser(schoolId, action, entityType, id, details);
        } catch (RuntimeException ignored) {
            // The delete itself has happened; a logging failure must not undo it.
        }
    }


    private final EnquiryRepository enquiryRepository;

    public EnquiryService(EnquiryRepository enquiryRepository) {
        this.enquiryRepository = enquiryRepository;
    }

    @Transactional
    public EnquiryDTO createEnquiry(EnquiryRequestDTO request) {
        Enquiry enquiry = Enquiry.builder()
                .id(UUID.randomUUID())
                .fullName(request.getFullName())
                .email(blankToNull(request.getEmail()))
                .mobileNumber(request.getMobileNumber().trim())
                .studentClass(request.getStudentClass())
                .query(request.getQuery())
                .build();

        Enquiry savedEnquiry = enquiryRepository.save(enquiry);
        return mapToDTO(savedEnquiry);
    }

    public static final java.util.Set<String> STATUSES =
        java.util.Set.of("NEW", "CONTACTED", "VISIT_SCHEDULED", "ADMITTED", "CLOSED");

    @Transactional(readOnly = true)
    public Page<EnquiryDTO> getAllEnquiries(Pageable pageable) {
        Pageable newestFirst = org.springframework.data.domain.PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
            org.springframework.data.domain.Sort.by(org.springframework.data.domain.Sort.Direction.DESC, "createdAt"));
        return enquiryRepository.findAll(newestFirst).map(this::mapToDTO);
    }

    /** Update the follow-up status and/or notes. Null fields are left unchanged. */
    @Transactional
    public EnquiryDTO updateFollowUp(UUID id, String status, String notes) {
        Enquiry enquiry = enquiryRepository.findById(id)
            .orElseThrow(() -> new com.mgps.common.exception.ResourceNotFoundException("Enquiry not found"));
        if (status != null) {
            String normalized = status.trim().toUpperCase();
            if (!STATUSES.contains(normalized)) {
                throw new IllegalArgumentException("Unknown enquiry status: " + status);
            }
            enquiry.setStatus(normalized);
        }
        if (notes != null) {
            enquiry.setNotes(notes.isBlank() ? null : notes.trim());
        }
        return mapToDTO(enquiryRepository.save(enquiry));
    }

    @Transactional
    public void delete(UUID id) {
        if (!enquiryRepository.existsById(id)) {
            throw new com.mgps.common.exception.ResourceNotFoundException("Enquiry not found");
        }
        enquiryRepository.deleteById(id);
        auditDelete(null, "ENQUIRY_DELETED", "ENQUIRY", id, java.util.Map.of());
    }

    private EnquiryDTO mapToDTO(Enquiry enquiry) {
        EnquiryDTO dto = EnquiryDTO.builder()
                .id(enquiry.getId())
                .fullName(enquiry.getFullName())
                .email(enquiry.getEmail())
                .mobileNumber(enquiry.getMobileNumber())
                .studentClass(enquiry.getStudentClass())
                .query(enquiry.getQuery())
                .createdAt(enquiry.getCreatedAt())
                .build();
        dto.setStatus(enquiry.getStatus() != null ? enquiry.getStatus() : "NEW");
        dto.setNotes(enquiry.getNotes());
        dto.setUpdatedAt(enquiry.getUpdatedAt());
        return dto;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
