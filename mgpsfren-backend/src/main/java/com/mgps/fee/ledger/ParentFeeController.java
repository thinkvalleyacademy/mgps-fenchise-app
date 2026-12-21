package com.mgps.fee.ledger;

import com.mgps.common.dto.ApiResponse;
import com.mgps.communication.controller.AnnouncementController;
import com.mgps.fee.ledger.LedgerDtos.ClaimRequest;
import com.mgps.storage.FileStorageService;
import org.springframework.core.io.Resource;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/**
 * Parents pay the school directly by UPI, then report the transaction number here; the office
 * confirms it against the bank and the receipt appears. Each call checks the child is theirs.
 */
@RestController
@RequestMapping("/fee-pay")
@PreAuthorize("isAuthenticated()")
public class ParentFeeController {

    private final FeeLedgerService service;
    private final FileStorageService files;

    public ParentFeeController(FeeLedgerService service, FileStorageService files) {
        this.service = service;
        this.files = files;
    }

    @GetMapping("/children/{studentId}")
    public ResponseEntity<ApiResponse<?>> ledger(@PathVariable UUID studentId) {
        return ResponseEntity.ok(ApiResponse.success(service.parentLedger(studentId), "Fees"));
    }

    @PostMapping("/children/{studentId}/upi-payments")
    public ResponseEntity<ApiResponse<?>> report(@PathVariable UUID studentId, @RequestBody ClaimRequest req) {
        return ResponseEntity.ok(ApiResponse.success(service.submitClaim(studentId, req), "Sent to the school to confirm"));
    }

    /** A receipt for its PDF: the child's parent or the office. */
    @GetMapping("/receipts/{receiptId}")
    public ResponseEntity<ApiResponse<?>> receipt(@PathVariable UUID receiptId) {
        return ResponseEntity.ok(ApiResponse.success(service.receipt(receiptId), "Receipt"));
    }

    @GetMapping("/upi-payments/{claimId}/proof")
    public ResponseEntity<Resource> proof(@PathVariable UUID claimId) {
        return AnnouncementController.fileResponse(files, service.proofOf(claimId), "payment-screenshot");
    }

    /** The school's uploaded UPI QR, for a parent of this child. */
    @GetMapping("/children/{studentId}/qr")
    public ResponseEntity<Resource> childQr(@PathVariable UUID studentId) {
        return AnnouncementController.fileResponse(files, service.qrForChild(studentId), "upi-qr");
    }

    /** The school's UPI QR, for anyone in the school. */
    @GetMapping("/qr")
    public ResponseEntity<Resource> qr(@RequestParam UUID schoolId) {
        return AnnouncementController.fileResponse(files, service.qrOf(schoolId), "upi-qr");
    }
}
