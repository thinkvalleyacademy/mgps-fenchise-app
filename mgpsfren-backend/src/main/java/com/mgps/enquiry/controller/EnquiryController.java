package com.mgps.enquiry.controller;

import com.mgps.common.dto.ApiResponse;
import com.mgps.enquiry.EnquiryRules;
import com.mgps.enquiry.dto.EnquiryRequestDTO;
import com.mgps.enquiry.service.EnquiryService;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

/**
 * Admission enquiries (#56, #42). The website form posts here without signing in; everything else is
 * for the branch office (its own branch) and head office (every branch, or a regional manager's branches).
 */
@RestController
@RequestMapping("/enquiries")
public class EnquiryController {

    private final EnquiryService service;

    public EnquiryController(EnquiryService service) {
        this.service = service;
    }

    /** Public: the website form. */
    @PostMapping
    public ResponseEntity<ApiResponse<?>> submit(@Valid @RequestBody EnquiryRequestDTO request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(service.createEnquiry(request), "Enquiry submitted successfully"));
    }

    /** Public: branches a family can pick on the website. */
    @GetMapping("/branches")
    public ResponseEntity<ApiResponse<?>> branches() {
        return ResponseEntity.ok(ApiResponse.success(service.publicBranches(), "Branches"));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<?>> list() {
        return ResponseEntity.ok(ApiResponse.success(service.list(), "Enquiries"));
    }

    @GetMapping("/access")
    public ResponseEntity<ApiResponse<?>> access() {
        return ResponseEntity.ok(ApiResponse.success(Map.of("access", service.access(), "stages", EnquiryRules.STAGES,
            "sources", EnquiryRules.SOURCES, "classes", EnquiryRules.CLASSES, "lostReasons", EnquiryRules.LOST_REASONS), "Access"));
    }

    @GetMapping("/report")
    public ResponseEntity<ApiResponse<?>> report(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                 @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ResponseEntity.ok(ApiResponse.success(service.report(from, to), "Enquiry report"));
    }

    @GetMapping("/same-number")
    public ResponseEntity<ApiResponse<?>> sameNumber(@RequestParam String mobile) {
        return ResponseEntity.ok(ApiResponse.success(service.sameNumber(mobile), "Same number"));
    }

    @GetMapping("/owners")
    public ResponseEntity<ApiResponse<?>> owners(@RequestParam UUID schoolId) {
        return ResponseEntity.ok(ApiResponse.success(service.owners(schoolId), "Office staff"));
    }

    /** Walk-in, phone or WhatsApp enquiry entered by the office. */
    @PostMapping("/new")
    public ResponseEntity<ApiResponse<?>> create(@RequestBody EnquiryService.NewEnquiry body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(service.createManual(body), "Enquiry added"));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<?>> detail(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success(service.detail(id), "Enquiry"));
    }

    @PatchMapping("/{id}")
    public ResponseEntity<ApiResponse<?>> update(@PathVariable UUID id, @RequestBody EnquiryService.Update body) {
        return ResponseEntity.ok(ApiResponse.success(service.update(id, body), "Enquiry updated"));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<ApiResponse<Void>> delete(@PathVariable UUID id) {
        service.delete(id);
        return ResponseEntity.ok(ApiResponse.success(null, "Enquiry deleted"));
    }
}
