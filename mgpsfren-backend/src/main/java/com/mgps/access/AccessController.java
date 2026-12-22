package com.mgps.access;

import com.mgps.access.AccessDtos.*;
import com.mgps.common.dto.ApiResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/access")
public class AccessController {

    private final AccessAdminService accessAdminService;

    public AccessController(AccessAdminService accessAdminService) {
        this.accessAdminService = accessAdminService;
    }

    @GetMapping("/me")
    public ResponseEntity<ApiResponse<?>> me() {
        return ResponseEntity.ok(ApiResponse.success(accessAdminService.getMyAccess(), "Access scope retrieved successfully"));
    }

    @GetMapping("/teachers/{userId}/classes")
    @PreAuthorize("hasAuthority('USER_UPDATE')")
    public ResponseEntity<ApiResponse<?>> teacherClasses(@PathVariable UUID userId) {
        return ResponseEntity.ok(ApiResponse.success(accessAdminService.getTeacherClasses(userId), "Teacher classes retrieved successfully"));
    }

    @PutMapping("/teachers/{userId}/classes")
    @PreAuthorize("hasAuthority('USER_UPDATE')")
    public ResponseEntity<ApiResponse<?>> setTeacherClasses(@PathVariable UUID userId, @RequestBody TeacherClassesRequest request) {
        return ResponseEntity.ok(ApiResponse.success(accessAdminService.setTeacherClasses(userId, request), "Teacher classes updated successfully"));
    }

    @GetMapping("/parents/{userId}/students")
    @PreAuthorize("hasAuthority('USER_UPDATE')")
    public ResponseEntity<ApiResponse<?>> parentStudents(@PathVariable UUID userId) {
        return ResponseEntity.ok(ApiResponse.success(accessAdminService.getParentStudents(userId), "Linked students retrieved successfully"));
    }

    @PutMapping("/parents/{userId}/students")
    @PreAuthorize("hasAuthority('USER_UPDATE')")
    public ResponseEntity<ApiResponse<?>> setParentStudents(@PathVariable UUID userId, @RequestBody ParentStudentsRequest request) {
        return ResponseEntity.ok(ApiResponse.success(accessAdminService.setParentStudents(userId, request), "Linked students updated successfully"));
    }

    /** Adoption: which enrolled children have a parent who can sign in, and has. School office only. */
    @GetMapping("/family-coverage")
    @PreAuthorize("hasAuthority('USER_UPDATE')")
    public ResponseEntity<ApiResponse<?>> familyCoverage(@RequestParam UUID schoolId) {
        return ResponseEntity.ok(ApiResponse.success(accessAdminService.familyCoverage(schoolId), "Family coverage"));
    }
}
