package com.mgps.fee.ledger;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface FeePaymentClaimRepository extends JpaRepository<FeePaymentClaim, UUID> {
    List<FeePaymentClaim> findBySchoolIdAndStatusOrderByCreatedAtAsc(UUID schoolId, String status);
    List<FeePaymentClaim> findTop100BySchoolIdAndStatusNotOrderByReviewedAtDesc(UUID schoolId, String status);
    List<FeePaymentClaim> findByStudentIdOrderByCreatedAtDesc(UUID studentId);
    long countBySchoolIdAndStatus(UUID schoolId, String status);
    long countByStudentIdAndStatus(UUID studentId, String status);
    boolean existsBySchoolIdAndTransactionRefIgnoreCaseAndStatusNot(UUID schoolId, String transactionRef, String status);
}
