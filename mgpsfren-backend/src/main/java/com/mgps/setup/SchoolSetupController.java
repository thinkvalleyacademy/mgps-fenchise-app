package com.mgps.setup;

import com.mgps.common.dto.ApiResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Guided setup: how complete a school's master data is, step by step. */
@RestController
@RequestMapping("/school-setup")
public class SchoolSetupController {

    private final SchoolSetupService service;

    public SchoolSetupController(SchoolSetupService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('ACADEMIC_MANAGE')")
    public ResponseEntity<ApiResponse<SchoolSetupService.SetupStatus>> status(@RequestParam UUID schoolId) {
        return ResponseEntity.ok(ApiResponse.success(service.status(schoolId), "Setup status"));
    }
}
