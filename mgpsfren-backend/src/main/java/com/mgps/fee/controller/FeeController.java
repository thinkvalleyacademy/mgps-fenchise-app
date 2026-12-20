package com.mgps.fee.controller;

import com.mgps.fee.dto.BulkFeePaymentRequestDTO;
import com.mgps.fee.dto.BulkFeePaymentResultDTO;
import com.mgps.fee.dto.FeeCategoryDTO;
import com.mgps.fee.dto.FeePaymentDTO;
import com.mgps.fee.dto.FeeReportDTOs.*;
import com.mgps.fee.dto.FeeSettingsDTO;
import com.mgps.fee.dto.FeeStructureDTO;
import com.mgps.fee.dto.StudentFeeDTO;
import com.mgps.fee.service.FeeService;
import com.mgps.common.dto.ApiResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/fees")
@PreAuthorize("hasAuthority('FEE_MANAGE')")
public class FeeController {

    @Autowired
    private FeeService feeService;

    // --- Fee Categories ---

    @PostMapping("/categories")
    public ResponseEntity<FeeCategoryDTO> createCategory(@RequestBody FeeCategoryDTO dto) {
        return ResponseEntity.ok(feeService.createCategory(dto));
    }

    @GetMapping("/categories")
    public ResponseEntity<List<FeeCategoryDTO>> getCategories(@RequestParam UUID schoolId) {
        return ResponseEntity.ok(feeService.getCategories(schoolId));
    }

    // --- Fee Structures ---

    @PostMapping("/structures")
    public ResponseEntity<List<FeeStructureDTO>> createStructure(@RequestBody FeeStructureDTO dto) {
        return ResponseEntity.ok(feeService.createStructure(dto));
    }

    @PutMapping("/structures/{id}")
    public ResponseEntity<FeeStructureDTO> updateStructure(@PathVariable UUID id, @RequestBody FeeStructureDTO dto) {
        return ResponseEntity.ok(feeService.updateStructure(id, dto));
    }

    @GetMapping("/structures")
    public ResponseEntity<List<FeeStructureDTO>> getStructures(@RequestParam UUID schoolId, @RequestParam UUID academicYearId) {
        return ResponseEntity.ok(feeService.getStructures(schoolId, academicYearId));
    }

    // --- Student Fees ---

    @PostMapping("/assign")
    public ResponseEntity<StudentFeeDTO> assignFee(@RequestParam UUID studentId, @RequestParam UUID structureId) {
        return ResponseEntity.ok(feeService.assignFeeToStudent(studentId, structureId));
    }

    @GetMapping("/student/{studentId}")
    public ResponseEntity<List<StudentFeeDTO>> getStudentFees(@PathVariable UUID studentId,
                                                              @RequestParam(required = false) UUID academicYearId) {
        return ResponseEntity.ok(feeService.getStudentFees(studentId, academicYearId));
    }

    @PatchMapping("/student-fees/{id}/discount")
    public ResponseEntity<ApiResponse<?>> applyDiscount(@PathVariable UUID id,
                                                        @RequestParam BigDecimal amount,
                                                        @RequestParam String reason) {
        feeService.applyDiscount(id, amount, reason);
        return ResponseEntity.ok(ApiResponse.success(null, "Discount applied successfully"));
    }

    // --- Payments ---

    @PostMapping("/payments")
    public ResponseEntity<FeePaymentDTO> processPayment(@RequestBody FeePaymentDTO dto) {
        return ResponseEntity.ok(feeService.processPayment(dto));
    }

    @PostMapping("/payments/bulk")
    public ResponseEntity<BulkFeePaymentResultDTO> processBulkPayment(@RequestBody BulkFeePaymentRequestDTO dto) {
        return ResponseEntity.ok(feeService.processBulkPayment(dto));
    }

    @GetMapping("/payments/recent")
    public ResponseEntity<List<FeePaymentDTO>> getRecentPayments(@RequestParam UUID schoolId) {
        return ResponseEntity.ok(feeService.getRecentPayments(schoolId));
    }

    // --- Fee Settings ---

    @GetMapping("/settings")
    public ResponseEntity<FeeSettingsDTO> getSettings(@RequestParam UUID schoolId) {
        return ResponseEntity.ok(feeService.getSettings(schoolId));
    }

    @PutMapping("/settings")
    public ResponseEntity<FeeSettingsDTO> updateSettings(@RequestParam UUID schoolId,
                                                          @RequestBody FeeSettingsDTO dto) {
        return ResponseEntity.ok(feeService.updateSettings(schoolId, dto.getYearlyDiscountPercent()));
    }

    // --- Reports ---

    @GetMapping("/reports/school-overall")
    public ResponseEntity<SchoolFeeReport> getSchoolReport(@RequestParam UUID schoolId, @RequestParam UUID academicYearId) {
        return ResponseEntity.ok(feeService.getSchoolOverallReport(schoolId, academicYearId));
    }

    @GetMapping("/reports/class-wise")
    public ResponseEntity<List<ClassFeeReport>> getClassReport(@RequestParam UUID schoolId, @RequestParam UUID academicYearId) {
        return ResponseEntity.ok(feeService.getClassWiseReport(schoolId, academicYearId));
    }

    @GetMapping("/reports/student-wise")
    public ResponseEntity<List<StudentFeeReport>> getStudentReport(@RequestParam UUID classId,
                                                                   @RequestParam(required = false) UUID academicYearId) {
        return ResponseEntity.ok(feeService.getStudentWiseReport(classId, academicYearId));
    }
}
