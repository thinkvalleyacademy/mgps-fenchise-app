package com.mgps.fee.repository;

import com.mgps.fee.entity.FeePayment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Repository
public interface FeePaymentRepository extends JpaRepository<FeePayment, UUID> {
    List<FeePayment> findBySchoolId(UUID schoolId);
    /** Newest first, limited in the database rather than after loading every payment. */
    List<FeePayment> findTop10BySchoolIdOrderByCreatedAtDesc(UUID schoolId);
    List<FeePayment> findByStudentFeeId(UUID studentFeeId);
    List<FeePayment> findByReceiptIdIn(java.util.Collection<UUID> receiptIds);
    List<FeePayment> findTop10BySchoolIdAndReversedFalseOrderByCreatedAtDesc(UUID schoolId);

    /**
     * Payments received in [from, to): receipt, time, mode, amount, transaction id, then the child
     * (id, first name, last name, admission no, class id) and the fee category's name.
     */
    @Query("select p.receiptNumber, p.paymentDate, p.paymentMode, p.amountPaid, p.transactionId, "
        + "s.id, s.firstName, s.lastName, s.admissionNumber, s.classId, c.name "
        + "from FeePayment p join p.studentFee f join f.student s "
        + "left join f.feeStructure fs left join fs.category c "
        + "where p.schoolId = :schoolId and p.reversed = false and p.paymentDate >= :from and p.paymentDate < :to "
        + "order by p.paymentDate")
    List<Object[]> findPaymentRows(@Param("schoolId") UUID schoolId, @Param("from") LocalDateTime from,
                                   @Param("to") LocalDateTime to);
}
