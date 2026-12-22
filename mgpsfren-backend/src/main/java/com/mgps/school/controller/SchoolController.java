package com.mgps.school.controller;

import com.mgps.common.dto.ApiResponse;
import com.mgps.school.dto.*;
import com.mgps.school.entity.SchoolStatus;
import com.mgps.school.service.DomainMappingService;
import com.mgps.tenant.TenantGuard;
import org.springframework.security.access.prepost.PreAuthorize;
import com.mgps.school.service.SchoolService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * REST Controller for School Management
 * Provides endpoints for school registration, management, and domain mapping
 * 
 * Base Path: /api/schools
 */
@RestController
@RequestMapping("/schools")
public class SchoolController {

    private static final Logger log = LoggerFactory.getLogger(SchoolController.class);
    
    @Autowired
    private SchoolService schoolService;
    
    @Autowired
    private DomainMappingService domainMappingService;

    @Autowired
    private TenantGuard tenantGuard;

    @Autowired
    private com.mgps.headoffice.HeadOfficeAccess headOfficeAccess;

    @Autowired
    private com.mgps.school.service.SchoolProfileService profileService;

    @Autowired
    private com.mgps.user.repository.AppUserRepository appUsers;

    private String callerName() {
        var auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof com.mgps.user.security.AuthenticatedUser u)) return null;
        return appUsers.findById(u.getUserId())
            .map(a -> ((a.getFirstName() == null ? "" : a.getFirstName()) + " " + (a.getLastName() == null ? "" : a.getLastName())).trim())
            .filter(n -> !n.isBlank()).orElse(u.getUsername());
    }
    
    /**
     * Register a new school
     * POST /api/schools
     */
    @PostMapping
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<?>> createSchool(@RequestBody SchoolRegistrationDTO dto) {
        log.info("Received request to create school: {}", dto.getName());
        
        SchoolCreatedDTO createdSchool = schoolService.registerSchool(dto);
        
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(ApiResponse.success(createdSchool, "School registered successfully"));
    }
    
    /**
     * Get school by ID
     * GET /api/schools/{schoolId}
     */
    @GetMapping("/{schoolId}")
    public ResponseEntity<ApiResponse<?>> getSchool(@PathVariable UUID schoolId) {
        log.info("Fetching school: {}", schoolId);

        tenantGuard.assertSchoolAccessible(schoolId);
        SchoolDTO school = schoolService.getSchoolById(schoolId);

        return ResponseEntity.ok(ApiResponse.success(school, "School retrieved successfully"));
    }

    @GetMapping("/{schoolId}/tenant-overview")
    public ResponseEntity<ApiResponse<?>> getTenantOverview(@PathVariable UUID schoolId) {
        tenantGuard.assertSchoolAccessible(schoolId);
        return ResponseEntity.ok(ApiResponse.success(
            schoolService.getTenantOverview(schoolId),
            "Tenant school information retrieved successfully"));
    }
    
    /**
     * Get all schools with pagination
     * GET /api/schools?page=0&size=20
     */
    @GetMapping
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'HO_READONLY', 'HO_FINANCE', 'HO_REGIONAL')")
    public ResponseEntity<ApiResponse<?>> getAllSchools(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) SchoolStatus status,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) UUID planId,
            @RequestParam(required = false) String city,
            @RequestParam(required = false) String sort) {
        Page<SchoolDTO> schools = schoolService.search(q, status, planId, city, sort, page, size, headOfficeAccess.visibleSchools());
        return ResponseEntity.ok(ApiResponse.success(schools, "Schools retrieved successfully"));
    }

    /** Status counts, cities and plans for the branch list's filters (#43). */
    @GetMapping("/facets")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'HO_READONLY', 'HO_FINANCE', 'HO_REGIONAL')")
    public ResponseEntity<ApiResponse<?>> facets() {
        return ResponseEntity.ok(ApiResponse.success(schoolService.facets(headOfficeAccess.visibleSchools()), "Branch filters"));
    }

    /** Is this short code free? Also suggests one from the city. */
    @GetMapping("/code-check")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<?>> codeCheck(@RequestParam(required = false) String code,
                                                    @RequestParam(required = false) String city,
                                                    @RequestParam(required = false) String name,
                                                    @RequestParam(required = false) UUID schoolId) {
        return ResponseEntity.ok(ApiResponse.success(profileService.check(code, city, name, schoolId), "Code checked"));
    }

    /**
     * Update school details
     * PUT /api/schools/{schoolId}
     */
    @PutMapping("/{schoolId}")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<?>> updateSchool(
            @PathVariable UUID schoolId,
            @RequestBody SchoolUpdateDTO dto) {
        
        log.info("Updating school: {}", schoolId);
        
        SchoolDTO updatedSchool = schoolService.updateSchool(schoolId, dto);
        
        return ResponseEntity.ok(ApiResponse.success(updatedSchool, "School updated successfully"));
    }
    
    /**
     * Change the school's brand colour (school admins: their own school only).
     * PUT /api/schools/{schoolId}/theme  {"themeColor": "#1A7F5A"}  — empty resets to default
     */
    @PutMapping("/{schoolId}/theme")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'SCHOOL_ADMIN', 'PRINCIPAL')")
    public ResponseEntity<ApiResponse<?>> updateTheme(@PathVariable UUID schoolId,
                                                      @RequestBody java.util.Map<String, String> body) {
        tenantGuard.assertSchoolAccessible(schoolId);
        String color = schoolService.updateThemeColor(schoolId, body == null ? null : body.get("themeColor"));
        java.util.Map<String, Object> result = new java.util.HashMap<>();
        result.put("themeColor", color);
        return ResponseEntity.ok(ApiResponse.success(result, "School theme updated"));
    }

    /**
     * Change school status
     * PATCH /api/schools/{schoolId}/status
     */
    @PatchMapping("/{schoolId}/status")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<?>> changeSchoolStatus(
            @PathVariable UUID schoolId,
            @RequestBody SchoolStatusDTO dto) {
        
        log.info("Changing school status to {}: {}", dto.getStatus(), schoolId);
        
        SchoolDTO updatedSchool = schoolService.changeStatus(schoolId, dto.getStatus(), dto.getReason(), callerName());
        
        return ResponseEntity.ok(ApiResponse.success(updatedSchool, "School status changed successfully"));
    }
    
    /**
     * Get school domains
     * GET /api/schools/{schoolId}/domains
     */
    @GetMapping("/{schoolId}/domains")
    public ResponseEntity<ApiResponse<?>> getSchoolDomains(@PathVariable UUID schoolId) {
        log.info("Fetching domains for school: {}", schoolId);

        tenantGuard.assertSchoolAccessible(schoolId);
        
        List<SchoolDomainDTO> domains = domainMappingService.getSchoolDomains(schoolId);
        
        return ResponseEntity.ok(ApiResponse.success(domains, "School domains retrieved successfully"));
    }
    
    /**
     * Add domain to school
     * POST /api/schools/{schoolId}/domains
     */
    @PostMapping("/{schoolId}/domains")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<?>> addDomain(
            @PathVariable UUID schoolId,
            @RequestBody SchoolDomainRequestDTO dto) {
        
        log.info("Adding domain to school {}: {}", schoolId, dto.getDomainName());
        
        domainMappingService.addDomain(schoolId, dto.getDomainName());
        
        List<SchoolDomainDTO> domains = domainMappingService.getSchoolDomains(schoolId);
        
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(ApiResponse.success(domains, "Domain added successfully"));
    }
}
