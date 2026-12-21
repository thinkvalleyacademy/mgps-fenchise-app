package com.mgps.student.controller;

import com.mgps.common.dto.ApiResponse;
import com.mgps.student.service.StudentBulkService;
import com.mgps.student.service.StudentBulkService.BulkRequest;
import com.mgps.student.service.StudentBulkService.ImportRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Many children at once: preview, then apply. Office roles only. */
@RestController
@RequestMapping("/students")
@PreAuthorize("hasAuthority('STUDENT_MANAGE')")
public class StudentBulkController {

    private final StudentBulkService bulk;

    public StudentBulkController(StudentBulkService bulk) {
        this.bulk = bulk;
    }

    @PostMapping("/bulk/preview")
    public ResponseEntity<ApiResponse<?>> preview(@RequestBody BulkRequest request) {
        return ResponseEntity.ok(ApiResponse.success(bulk.preview(request), "Preview ready"));
    }

    @PostMapping("/bulk/apply")
    public ResponseEntity<ApiResponse<?>> apply(@RequestBody BulkRequest request) {
        return ResponseEntity.ok(ApiResponse.success(bulk.apply(request), "Children updated"));
    }

    @PostMapping("/import/preview")
    public ResponseEntity<ApiResponse<?>> previewImport(@RequestBody ImportRequest request) {
        return ResponseEntity.ok(ApiResponse.success(bulk.previewImport(request), "Import checked"));
    }

    @PostMapping("/import")
    public ResponseEntity<ApiResponse<?>> importStudents(@RequestBody ImportRequest request) {
        return ResponseEntity.ok(ApiResponse.success(bulk.importStudents(request), "Children imported"));
    }
}
