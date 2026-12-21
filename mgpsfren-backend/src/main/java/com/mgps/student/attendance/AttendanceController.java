package com.mgps.student.attendance;

import com.mgps.common.dto.ApiResponse;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.UUID;

@RestController
@RequestMapping("/students/attendance")
public class AttendanceController {

    private final AttendanceService service;

    public AttendanceController(AttendanceService service) {
        this.service = service;
    }

    @GetMapping("/month")
    @PreAuthorize("hasAnyAuthority('ATTENDANCE_VIEW','ATTENDANCE_MARK')")
    public ResponseEntity<ApiResponse<?>> month(@RequestParam UUID schoolId, @RequestParam UUID classId, @RequestParam(required = false) String month) {
        return ResponseEntity.ok(ApiResponse.success(service.classMonth(schoolId, classId, month), "Attendance for the month"));
    }

    @GetMapping("/history/{studentId}")
    @PreAuthorize("hasAnyAuthority('ATTENDANCE_VIEW','ATTENDANCE_MARK')")
    public ResponseEntity<ApiResponse<?>> history(@PathVariable UUID studentId,
                                                  @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                  @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ResponseEntity.ok(ApiResponse.success(service.childHistory(studentId, from, to), "Attendance history"));
    }

    @PostMapping("/correct")
    @PreAuthorize("hasAnyAuthority('ATTENDANCE_VIEW','ATTENDANCE_MARK')")
    public ResponseEntity<ApiResponse<?>> correct(@RequestBody AttendanceService.Correction body) {
        return ResponseEntity.ok(ApiResponse.success(service.correct(body), "Attendance corrected"));
    }

    @PostMapping("/{studentId}/whatsapp")
    @PreAuthorize("hasAnyAuthority('ATTENDANCE_VIEW','ATTENDANCE_MARK')")
    public ResponseEntity<ApiResponse<?>> whatsapp(@PathVariable UUID studentId,
                                                   @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return ResponseEntity.ok(ApiResponse.success(service.whatsapp(studentId, date), "WhatsApp message ready"));
    }
}
