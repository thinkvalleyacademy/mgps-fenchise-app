package com.mgps.billing.repository;

import com.mgps.billing.entity.BillingInvoice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import java.util.List;
import java.util.UUID;

public interface BillingInvoiceRepository extends JpaRepository<BillingInvoice, UUID> {
    List<BillingInvoice> findBySchoolIdOrderByIssuedOnDescNumberDesc(UUID schoolId);
    List<BillingInvoice> findAllByOrderByIssuedOnDescNumberDesc();
    List<BillingInvoice> findByStatusIn(List<String> statuses);
    @Query("select count(i) from BillingInvoice i where i.number like concat(:prefix, '%')")
    long countByPrefix(String prefix);
    boolean existsBySchoolIdAndPeriodStartAndStatusNot(UUID schoolId, java.time.LocalDate periodStart, String status);
}
