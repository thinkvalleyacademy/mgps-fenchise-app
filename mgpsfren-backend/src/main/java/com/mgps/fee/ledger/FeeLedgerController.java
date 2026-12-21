package com.mgps.fee.ledger;

import com.mgps.common.dto.ApiResponse;
import com.mgps.fee.ledger.LedgerDtos.*;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

/** Office side of fees (#25): ledger, part payments, UPI checks, reversals, day book, payment settings, sibling discount. */
@RestController
@RequestMapping("/fees")
@PreAuthorize("hasAuthority('FEE_MANAGE')")
public class FeeLedgerController {

    private final FeeLedgerService service;

    public FeeLedgerController(FeeLedgerService service) {
        this.service = service;
    }

    @GetMapping("/ledger/{studentId}")
    public ResponseEntity<ApiResponse<?>> ledger(@PathVariable UUID studentId, @RequestParam(required = false) UUID academicYearId) {
        return ok(service.officeLedger(studentId, academicYearId), "Ledger");
    }

    @PostMapping("/payments/allocate")
    public ResponseEntity<ApiResponse<?>> collect(@RequestBody PayRequest req) {
        return ok(service.collect(req), "Payment recorded");
    }

    @PostMapping("/receipts/{id}/reverse")
    public ResponseEntity<ApiResponse<?>> reverse(@PathVariable UUID id, @RequestBody Reverse req) {
        return ok(service.reverse(id, req), "Receipt reversed");
    }

    /** status: pending (default) or done. */
    @GetMapping("/upi-payments")
    public ResponseEntity<ApiResponse<?>> claims(@RequestParam UUID schoolId, @RequestParam(required = false) String status) {
        return ok(service.claimsFor(schoolId, status), "UPI payments");
    }

    @GetMapping("/upi-payments/count")
    public ResponseEntity<ApiResponse<?>> pending(@RequestParam UUID schoolId) {
        return ok(Map.of("pending", service.pendingClaims(schoolId)), "Pending");
    }

    @PostMapping("/upi-payments/{id}/verify")
    public ResponseEntity<ApiResponse<?>> verify(@PathVariable UUID id, @RequestBody(required = false) Review review) {
        return ok(service.verify(id, review), "Payment confirmed");
    }

    @PostMapping("/upi-payments/{id}/reject")
    public ResponseEntity<ApiResponse<?>> reject(@PathVariable UUID id, @RequestBody Review review) {
        return ok(service.reject(id, review), "Parent told");
    }

    @GetMapping("/daybook")
    public ResponseEntity<ApiResponse<?>> dayBook(@RequestParam UUID schoolId,
                                                  @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return ok(service.dayBook(schoolId, date), "Day book");
    }

    @PostMapping("/daybook/close")
    public ResponseEntity<ApiResponse<?>> closeDay(@RequestBody CloseDay req) {
        return ok(service.closeDay(req), "Day closed");
    }

    @GetMapping("/payment-settings")
    public ResponseEntity<ApiResponse<?>> settings(@RequestParam UUID schoolId) {
        return ok(service.settings(schoolId), "Payment settings");
    }

    @PutMapping("/payment-settings")
    public ResponseEntity<ApiResponse<?>> saveSettings(@RequestParam UUID schoolId, @RequestBody SettingsInput in) {
        return ok(service.saveSettings(schoolId, in), "Saved");
    }

    @PostMapping("/sibling-discount")
    public ResponseEntity<ApiResponse<?>> sibling(@RequestParam UUID schoolId, @RequestParam(required = false) UUID academicYearId,
                                                  @RequestParam(defaultValue = "false") boolean apply) {
        return ok(service.siblingDiscount(schoolId, academicYearId, apply), apply ? "Sibling discount applied" : "Preview");
    }

    private static ResponseEntity<ApiResponse<?>> ok(Object data, String message) {
        return ResponseEntity.ok(ApiResponse.success(data, message));
    }
}
