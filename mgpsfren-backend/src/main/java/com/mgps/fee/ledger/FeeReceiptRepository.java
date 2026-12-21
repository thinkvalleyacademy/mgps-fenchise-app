package com.mgps.fee.ledger;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public interface FeeReceiptRepository extends JpaRepository<FeeReceipt, UUID> {
    List<FeeReceipt> findByStudentIdOrderByReceiptDateDesc(UUID studentId);
    List<FeeReceipt> findBySchoolIdAndReceiptDateGreaterThanEqualAndReceiptDateLessThanOrderByReceiptDate(UUID schoolId, LocalDateTime from, LocalDateTime to);
    List<FeeReceipt> findBySchoolIdAndReversedAtGreaterThanEqualAndReversedAtLessThanOrderByReversedAt(UUID schoolId, LocalDateTime from, LocalDateTime to);
    boolean existsBySchoolIdAndStatusAndTransactionIdIgnoreCase(UUID schoolId, String status, String transactionId);
    java.util.Optional<FeeReceipt> findFirstBySchoolIdAndStatusAndTransactionIdIgnoreCase(UUID schoolId, String status, String transactionId);

    /** Takes the next number in the series, creating the series at 1. Safe when two people collect at once. */
    @Query(value = "INSERT INTO fee_receipt_series (school_id, series, next_value) VALUES (:schoolId, :series, 2) "
        + "ON CONFLICT (school_id, series) DO UPDATE SET next_value = fee_receipt_series.next_value + 1 "
        + "RETURNING next_value - 1", nativeQuery = true)
    Integer takeNumber(@Param("schoolId") UUID schoolId, @Param("series") String series);

    @Query(value = "SELECT COALESCE((SELECT next_value FROM fee_receipt_series WHERE school_id = :schoolId AND series = :series), 1)", nativeQuery = true)
    Integer peekNumber(@Param("schoolId") UUID schoolId, @Param("series") String series);
}
