package com.mgps.billing.repository;

import com.mgps.billing.entity.BillingPayment;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.UUID;

public interface BillingPaymentRepository extends JpaRepository<BillingPayment, UUID> {
    List<BillingPayment> findByInvoiceIdOrderByPaidOnAscCreatedAtAsc(UUID invoiceId);
    List<BillingPayment> findBySchoolIdOrderByPaidOnDescCreatedAtDesc(UUID schoolId);
    List<BillingPayment> findAllByOrderByPaidOnDescCreatedAtDesc();
    boolean existsByMethodAndReference(String method, String reference);
}
