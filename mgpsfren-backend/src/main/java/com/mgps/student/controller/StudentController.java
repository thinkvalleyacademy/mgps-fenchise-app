package com.mgps.student.controller;

import com.mgps.common.dto.ApiResponse;
import com.mgps.student.dto.StudentDtos.*;
import com.mgps.student.service.StudentService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/students")
public class StudentController {

    private static final java.util.Set<String> DOCUMENT_MIME = java.util.Set.of(
        "image/png", "image/jpeg", "image/webp", "application/pdf");

    private final StudentService studentService;
    private final com.mgps.storage.FileStorageService fileStorageService;

    @org.springframework.beans.factory.annotation.Autowired
    public StudentController(StudentService studentService, com.mgps.storage.FileStorageService fileStorageService) {
        this.studentService = studentService;
        this.fileStorageService = fileStorageService;
    }

    public StudentController(StudentService studentService) {
        this(studentService, null);
    }

    @PostMapping("/admission")
    @PreAuthorize("hasAuthority('STUDENT_MANAGE')")
    public ResponseEntity<ApiResponse<?>> admit(@RequestBody StudentAdmissionRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(ApiResponse.success(studentService.admitStudent(request), "Student admitted successfully"));
    }

    @GetMapping("/{studentId}/contact")
    @PreAuthorize("hasAuthority('PERSONAL_DATA_VIEW')")
    public ResponseEntity<ApiResponse<?>> revealContact(@PathVariable UUID studentId) {
        return ResponseEntity.ok(ApiResponse.success(studentService.revealContact(studentId), "Contact retrieved"));
    }

    @GetMapping("/{studentId}")
    @PreAuthorize("hasAnyAuthority('STUDENT_MANAGE','STUDENT_VIEW')")
    public ResponseEntity<ApiResponse<?>> getStudent(@PathVariable UUID studentId) {
        return ResponseEntity.ok(ApiResponse.success(studentService.getStudent(studentId), "Student retrieved successfully"));
    }

    @PutMapping("/{studentId}")
    @PreAuthorize("hasAuthority('STUDENT_MANAGE')")
    public ResponseEntity<ApiResponse<?>> updateStudent(@PathVariable UUID studentId,
                                                        @RequestBody StudentUpdateRequest request) {
        return ResponseEntity.ok(ApiResponse.success(studentService.updateStudent(studentId, request), "Student updated successfully"));
    }

    @DeleteMapping("/{studentId}")
    @PreAuthorize("hasAuthority('STUDENT_MANAGE')")
    public ResponseEntity<ApiResponse<?>> deleteStudent(@PathVariable UUID studentId) {
        studentService.deleteStudent(studentId);
        return ResponseEntity.ok(ApiResponse.success(null, "Student deleted successfully"));
    }

    @GetMapping
    @PreAuthorize("hasAnyAuthority('STUDENT_MANAGE','STUDENT_VIEW')")
    public ResponseEntity<ApiResponse<?>> listStudents(@RequestParam UUID schoolId,
                                                       @RequestParam(defaultValue = "0") int page,
                                                       @RequestParam(defaultValue = "20") int size) {
        Pageable pageable = PageRequest.of(page, size);
        Page<StudentResponse> students = studentService.getStudentsBySchool(schoolId, pageable);
        return ResponseEntity.ok(ApiResponse.success(students, "Students retrieved successfully"));
    }

    @GetMapping("/class")
    @PreAuthorize("hasAnyAuthority('STUDENT_MANAGE','STUDENT_VIEW')")
    public ResponseEntity<ApiResponse<?>> listByClass(@RequestParam UUID schoolId,
                                                      @RequestParam UUID classId) {
        return ResponseEntity.ok(ApiResponse.success(studentService.getStudentsByClass(schoolId, classId), "Class students retrieved successfully"));
    }

    @PatchMapping("/{studentId}/assign-class")
    @PreAuthorize("hasAuthority('STUDENT_MANAGE')")
    public ResponseEntity<ApiResponse<?>> assignClass(@PathVariable UUID studentId,
                                                      @RequestBody StudentAssignmentRequest request) {
        return ResponseEntity.ok(ApiResponse.success(studentService.assignClass(studentId, request), "Student assigned successfully"));
    }

    @PatchMapping("/{studentId}/promote")
    @PreAuthorize("hasAuthority('STUDENT_MANAGE')")
    public ResponseEntity<ApiResponse<?>> promote(@PathVariable UUID studentId,
                                                  @RequestBody StudentPromotionRequest request) {
        return ResponseEntity.ok(ApiResponse.success(studentService.promoteStudent(studentId, request), "Student promoted successfully"));
    }

    @PatchMapping("/{studentId}/transfer")
    @PreAuthorize("hasAuthority('STUDENT_MANAGE')")
    public ResponseEntity<ApiResponse<?>> transfer(@PathVariable UUID studentId,
                                                   @RequestBody StudentTransferRequest request) {
        return ResponseEntity.ok(ApiResponse.success(studentService.transferStudent(studentId, request), "Student transfer updated successfully"));
    }

    @GetMapping("/attendance/class")
    @PreAuthorize("hasAnyAuthority('ATTENDANCE_VIEW','ATTENDANCE_MARK')")
    public ResponseEntity<ApiResponse<?>> classAttendance(@RequestParam UUID schoolId,
                                                          @RequestParam UUID classId,
                                                          @RequestParam(required = false)
                                                          @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE)
                                                          java.time.LocalDate date) {
        return ResponseEntity.ok(ApiResponse.success(studentService.getClassAttendance(schoolId, classId, date), "Class attendance retrieved successfully"));
    }

    @PostMapping("/attendance/class")
    @PreAuthorize("hasAuthority('ATTENDANCE_MARK')")
    public ResponseEntity<ApiResponse<?>> markClassAttendance(@RequestBody ClassAttendanceRequest request) {
        return ResponseEntity.ok(ApiResponse.success(studentService.markClassAttendance(request), "Class attendance saved successfully"));
    }

    @PostMapping("/{studentId}/attendance")
    @PreAuthorize("hasAuthority('ATTENDANCE_MARK')")
    public ResponseEntity<ApiResponse<?>> markAttendance(@PathVariable UUID studentId,
                                                         @RequestBody StudentAttendanceRequest request) {
        return ResponseEntity.ok(ApiResponse.success(studentService.markAttendance(studentId, request), "Attendance marked successfully"));
    }

    @GetMapping("/{studentId}/attendance/summary")
    @PreAuthorize("hasAnyAuthority('ATTENDANCE_VIEW','STUDENT_MANAGE')")
    public ResponseEntity<ApiResponse<?>> attendanceSummary(@PathVariable UUID studentId) {
        return ResponseEntity.ok(ApiResponse.success(studentService.getAttendanceSummary(studentId), "Attendance summary retrieved successfully"));
    }

    @PostMapping("/{studentId}/documents")
    @PreAuthorize("hasAuthority('STUDENT_MANAGE')")
    public ResponseEntity<ApiResponse<?>> uploadDocument(@PathVariable UUID studentId,
                                                         @RequestBody StudentDocumentUploadRequest request) {
        if (com.mgps.storage.FileStorageService.isDataUrl(request.getFileUrl())) {
            // Uploaded from the app: keep the file in a private folder, served only via downloadDocument.
            String data = request.getFileUrl();
            int comma = data.indexOf(',');
            String mime = comma > 5 ? data.substring(5, comma).split(";")[0].toLowerCase() : "";
            if (!DOCUMENT_MIME.contains(mime)) {
                throw new com.mgps.common.exception.BusinessLogicException("Only PDF, PNG, JPG or WEBP documents are allowed");
            }
            UUID schoolId = studentService.getStudent(studentId).getSchoolId();
            request.setFileUrl(fileStorageService.storeDataUrl(schoolId,
                com.mgps.storage.FileStorageService.PRIVATE_STUDENT_DOCUMENTS, data));
        }
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(ApiResponse.success(studentService.uploadDocument(studentId, request), "Student document uploaded successfully"));
    }

    @GetMapping("/{studentId}/documents")
    @PreAuthorize("hasAuthority('STUDENT_MANAGE')")
    public ResponseEntity<ApiResponse<?>> listDocuments(@PathVariable UUID studentId) {
        return ResponseEntity.ok(ApiResponse.success(studentService.getDocuments(studentId), "Student documents retrieved successfully"));
    }

    @GetMapping("/{studentId}/documents/{documentId}/file")
    @PreAuthorize("hasAuthority('STUDENT_MANAGE')")
    public ResponseEntity<org.springframework.core.io.Resource> downloadDocument(@PathVariable UUID studentId,
                                                                               @PathVariable UUID documentId) {
        StudentDocumentResponse doc = studentService.getDocuments(studentId).stream()
            .filter(d -> documentId.equals(d.getDocumentId()))
            .findFirst()
            .orElseThrow(() -> new com.mgps.common.exception.ResourceNotFoundException("Document not found"));
        if (!com.mgps.storage.FileStorageService.isStoredReference(doc.getFileUrl())) {
            throw new com.mgps.common.exception.ResourceNotFoundException("Document has no stored file");
        }
        String name = doc.getFileName() != null ? doc.getFileName().replaceAll("[^A-Za-z0-9._-]", "_") : "document";
        return ResponseEntity.ok()
            .contentType(org.springframework.http.MediaType.parseMediaType(fileStorageService.contentTypeOfReference(doc.getFileUrl())))
            .header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + name + "\"")
            .header(org.springframework.http.HttpHeaders.CACHE_CONTROL, "private, no-store")
            .body(fileStorageService.openReference(doc.getFileUrl()));
    }

    @GetMapping("/{studentId}/transfer-certificate")
    @PreAuthorize("hasAuthority('STUDENT_MANAGE')")
    public ResponseEntity<ApiResponse<?>> transferCertificate(@PathVariable UUID studentId) {
        return ResponseEntity.ok(ApiResponse.success(studentService.generateTransferCertificate(studentId), "Transfer certificate generated successfully"));
    }
}
