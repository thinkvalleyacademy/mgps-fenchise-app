package com.mgps.billing;

import com.mgps.common.dto.ApiResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

/** Franchise billing for head office (#39). Finance and the super admin change things; other head-office roles read. */
@RestController
@RequestMapping("/billing")
@PreAuthorize("hasAnyRole('SUPER_ADMIN', 'HO_READONLY', 'HO_FINANCE', 'HO_REGIONAL')")
public class BillingController {
    private static final String MANAGE = "hasAnyRole('SUPER_ADMIN', 'HO_FINANCE')";
    private final BillingService billing;

    public BillingController(BillingService billing) {
        this.billing = billing;
    }

    @GetMapping("/overview")
    public ResponseEntity<ApiResponse<?>> overview() {
        return ResponseEntity.ok(ApiResponse.success(billing.overview(), "Billing overview"));
    }

    @GetMapping("/branches/{schoolId}")
    public ResponseEntity<ApiResponse<?>> branch(@PathVariable UUID schoolId) {
        return ResponseEntity.ok(ApiResponse.success(billing.branchDetail(schoolId), "Branch billing"));
    }

    @GetMapping("/invoices")
    public ResponseEntity<ApiResponse<?>> invoices(@RequestParam(required = false) String status, @RequestParam(required = false) UUID schoolId) {
        return ResponseEntity.ok(ApiResponse.success(billing.invoiceList(status, schoolId), "Invoices"));
    }

    @GetMapping("/invoices/{id}")
    public ResponseEntity<ApiResponse<?>> invoice(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success(billing.invoice(id), "Invoice"));
    }

    public record SubscriptionChange(String planId, String cycle, String status, LocalDate trialEndsOn, String notes) {}

    @PutMapping("/branches/{schoolId}/subscription")
    @PreAuthorize(MANAGE)
    public ResponseEntity<ApiResponse<?>> change(@PathVariable UUID schoolId, @RequestBody SubscriptionChange body) {
        return ResponseEntity.ok(ApiResponse.success(
            billing.changeSubscription(schoolId, body.planId(), body.cycle(), body.status(), body.trialEndsOn(), body.notes()), "Subscription updated"));
    }

    @PostMapping("/branches/{schoolId}/invoices")
    @PreAuthorize(MANAGE)
    public ResponseEntity<ApiResponse<?>> issue(@PathVariable UUID schoolId) {
        return ResponseEntity.ok(ApiResponse.success(billing.issueNext(schoolId), "Invoice issued"));
    }

    public record PaymentBody(BigDecimal amount, LocalDate paidOn, String method, String reference, String note) {}

    @PostMapping("/invoices/{id}/payments")
    @PreAuthorize(MANAGE)
    public ResponseEntity<ApiResponse<?>> pay(@PathVariable UUID id, @RequestBody PaymentBody body) {
        return ResponseEntity.ok(ApiResponse.success(
            billing.recordPayment(id, body.amount(), body.paidOn(), body.method(), body.reference(), body.note()), "Payment recorded"));
    }

    @PostMapping("/invoices/{id}/void")
    @PreAuthorize(MANAGE)
    public ResponseEntity<ApiResponse<?>> voidInvoice(@PathVariable UUID id, @RequestBody Map<String, String> body) {
        return ResponseEntity.ok(ApiResponse.success(billing.voidInvoice(id, body == null ? null : body.get("reason")), "Invoice cancelled"));
    }
}
