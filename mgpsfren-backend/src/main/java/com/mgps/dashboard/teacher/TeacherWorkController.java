package com.mgps.dashboard.teacher;

import com.mgps.common.dto.ApiResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

/** The teacher's to-do list and their own leave (#73). */
@RestController
public class TeacherWorkController {
    private static final String STAFF = "hasAnyRole('SCHOOL_ADMIN', 'PRINCIPAL', 'TEACHER', 'STAFF', 'ACCOUNTANT')";
    private final TeacherWorkService service;

    public TeacherWorkController(TeacherWorkService service) {
        this.service = service;
    }

    @GetMapping("/teacher/work")
    @PreAuthorize(STAFF)
    public ResponseEntity<ApiResponse<?>> work() {
        return ResponseEntity.ok(ApiResponse.success(service.work(), "OK"));
    }

    @GetMapping("/staff/me/leave")
    @PreAuthorize(STAFF)
    public ResponseEntity<ApiResponse<?>> myLeave() {
        return ResponseEntity.ok(ApiResponse.success(service.myLeave(), "OK"));
    }

    public record LeaveAsk(String leaveType, LocalDate startDate, LocalDate endDate, String reason) {}

    @PostMapping("/staff/me/leave")
    @PreAuthorize(STAFF)
    public ResponseEntity<ApiResponse<?>> askLeave(@RequestBody LeaveAsk body) {
        return ResponseEntity.ok(ApiResponse.success(service.askLeave(body.leaveType(), body.startDate(), body.endDate(), body.reason()), "Leave request sent"));
    }
}
