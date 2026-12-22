package com.mgps.school.service;

import com.mgps.common.exception.DuplicateResourceException;
import com.mgps.common.exception.ResourceNotFoundException;
import com.mgps.common.util.PiiMasking;
import com.mgps.school.dto.*;
import com.mgps.school.entity.School;
import com.mgps.school.entity.SchoolDomain;
import com.mgps.school.entity.SchoolStatus;
import com.mgps.school.entity.SubscriptionPlan;
import com.mgps.school.exception.DatabaseProvisioningException;
import com.mgps.school.repository.SchoolDomainRepository;
import com.mgps.school.repository.SchoolRepository;
import com.mgps.school.repository.SubscriptionPlanRepository;
import com.mgps.storage.FileStorageService;
import com.mgps.tenant.RoutingDataSource;
import com.mgps.tenant.TenantNamingUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Service for School Management
 * Handles school registration, provisioning, and domain management
 */
@Service
public class SchoolService {

    private static final Logger log = LoggerFactory.getLogger(SchoolService.class);
    
    @Autowired
    private SchoolRepository schoolRepository;
    
    @Autowired
    private SchoolDomainRepository schoolDomainRepository;
    
    @Autowired
    private SubscriptionPlanRepository subscriptionPlanRepository;
    
    @Autowired
    private DatabaseProvisioningService databaseProvisioningService;
    
    @Autowired
    private DomainMappingService domainMappingService;
    
    @Autowired
    private RoutingDataSource routingDataSource;

    @Autowired
    private TenantSchoolDataService tenantSchoolDataService;

    @Autowired
    private FileStorageService fileStorageService;

    @Autowired
    private com.mgps.tenant.TenantExecutionService tenantExecutionService;

    @Autowired
    private SchoolProfileService profileService;

    @Autowired(required = false)
    private SchoolAccessGate accessGate;

    @Autowired(required = false)
    private com.mgps.academic.repository.AcademicYearRepository academicYearRepository;

    @Autowired(required = false)
    private com.mgps.audit.ActivityLogService activityLog;

    /**
     * Register a new school
     * Steps:
     * 1. Validate input
     * 2. Check duplicate email
     * 3. Create school record in master DB
     * 4. Generate database name
     * 5. Provision tenant database
     * 6. Create primary domain mapping
     * 7. Register datasource for routing
     */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public SchoolCreatedDTO registerSchool(SchoolRegistrationDTO dto) {
        log.info("Registering new school: {}", dto.getName());
        
        // Validation
        if (schoolRepository.existsByAdminEmail(dto.getAdminEmail())) {
            log.warn("Attempt to register school with existing email: {}", PiiMasking.maskEmail(dto.getAdminEmail()));
            throw new DuplicateResourceException("School with this email already exists");
        }

        if (dto.getLogoUrl() == null || dto.getLogoUrl().isBlank()) {
            throw new IllegalArgumentException("School logo is required");
        }
        
        // Verify subscription plan exists
        UUID planId = dto.getSubscriptionPlanId();
        SubscriptionPlan plan;

        if (planId == null) {
            log.warn("No subscription plan ID provided, attempting to find the default FREE plan first");
            plan = subscriptionPlanRepository.findByPlanName("FREE")
                .or(() -> subscriptionPlanRepository.findByPlanName("BASIC"))
                .or(() -> subscriptionPlanRepository.findAll().stream()
                    .filter(SubscriptionPlan::getIsActive)
                    .findFirst())
                .orElseThrow(() -> new ResourceNotFoundException("No subscription plans available in the system"));
        } else {
            plan = subscriptionPlanRepository.findById(planId)
                .orElseThrow(() -> new ResourceNotFoundException("Subscription plan not found"));
        }

        // Create school entity
        UUID schoolId = UUID.randomUUID();
        String logoUrl = FileStorageService.isDataUrl(dto.getLogoUrl())
            ? fileStorageService.storeDataUrl(schoolId, "logos", dto.getLogoUrl())
            : dto.getLogoUrl();
        School school = School.builder()
            .id(schoolId)
            .name(dto.getName())
            .adminEmail(dto.getAdminEmail())
            .adminPhone(dto.getAdminPhone())
            .address(dto.getAddress())
            .city(dto.getCity())
            .state(dto.getState())
            .postalCode(dto.getPostalCode())
            .logoUrl(logoUrl)
            .subscriptionPlan(plan)
            .status(SchoolStatus.ACTIVE)
            .build();
        school.setThemeColor(normalizeThemeColor(dto.getThemeColor()));
        profileService.apply(school, dto.getProfile(), true);
        java.time.LocalDate[] session = dto.getSessionStart() != null && dto.getSessionEnd() != null
            ? new java.time.LocalDate[]{dto.getSessionStart(), dto.getSessionEnd()}
            : com.mgps.school.SchoolProfileRules.sessionFor(java.time.LocalDate.now(java.time.ZoneId.of(com.mgps.school.SchoolProfileRules.timezone(school.getTimezone()))));
        com.mgps.school.SchoolProfileRules.checkSession(session[0], session[1]);
        
        // Generate database name and tenant key from school metadata
        String databaseName = generateDatabaseName(dto.getName(), dto.getCity(), dto.getPostalCode());
        school.setDatabaseName(databaseName);
        
        // Save to master DB
        School savedSchool = schoolRepository.save(school);
        log.info("School created in master database: {} (ID: {})", savedSchool.getName(), savedSchool.getId());
        
        // Provision tenant database
        try {
            databaseProvisioningService.provisionDatabase(savedSchool);
            log.info("Database provisioned for school: {}", savedSchool.getName());
        } catch (Exception e) {
            log.error("Failed to provision database for school", e);
            // Rollback school creation if provisioning fails
            schoolRepository.delete(savedSchool);
            throw new DatabaseProvisioningException("Failed to provision school database", e);
        }
        
        // Create primary domain mapping
        String primaryDomain = generatePrimaryDomain(savedSchool.getName());
        SchoolDomain domain = domainMappingService.createPrimaryDomain(savedSchool, primaryDomain);
        log.info("Primary domain created for school: {}", primaryDomain);
        
        // Register datasource for tenant routing
        try {
            databaseProvisioningService.registerDataSource(routingDataSource, savedSchool);
            tenantSchoolDataService.synchronizeSnapshot(savedSchool);
            log.info("Datasource registered for school: {}", schoolId);
        } catch (Exception e) {
            log.error("Failed to register datasource for school", e);
            // Non-critical error, but log it
        }

        // Open the first session so the branch can add classes straight away (#43).
        if (academicYearRepository != null) {
            try {
                tenantExecutionService.inTenant(savedSchool, () -> {
                    if (academicYearRepository.findBySchoolIdAndIsActiveTrue(savedSchool.getId()).isEmpty()) {
                        java.time.LocalDateTime now = java.time.LocalDateTime.now();
                        academicYearRepository.save(new com.mgps.academic.entity.AcademicYear(UUID.randomUUID(), savedSchool.getId(),
                            com.mgps.school.SchoolProfileRules.sessionName(session[0], session[1]), session[0], session[1], true, now, now));
                    }
                });
            } catch (Exception e) {
                log.error("Could not open the first session for school {}", savedSchool.getId(), e);
            }
        }

        // Return response DTO
        return SchoolCreatedDTO.builder()
            .schoolId(savedSchool.getId())
            .name(savedSchool.getName())
            .databaseName(databaseName)
            .adminUrl(domain.getDomainName())
            .status(savedSchool.getStatus())
            .createdAt(savedSchool.getCreatedAt())
            .build();
    }
    
    /**
     * Get school by ID with full details
     */
    @Transactional(readOnly = true)
    public SchoolDTO getSchoolById(UUID schoolId) {
        School school = schoolRepository.findById(schoolId)
            .orElseThrow(() -> new ResourceNotFoundException("School not found"));
        return mapToDTO(school);
    }
    
    /**
     * Get all schools with pagination
     */
    @Transactional(readOnly = true)
    public Page<SchoolDTO> getAllSchools(Pageable pageable) {
        return schoolRepository.findAll(pageable)
            .map(this::mapToDTO);
    }
    
    /**
     * The branch list (#43): search by name, code, city, territory, owner or admin email; filter by status,
     * plan and city; sort; page. {@code visible} limits a regional manager to their branches.
     */
    @Transactional(readOnly = true)
    public Page<SchoolDTO> search(String q, SchoolStatus status, UUID planId, String city, String sort, int page, int size,
                                  java.util.Optional<java.util.Set<UUID>> visible) {
        String needle = q == null ? "" : q.trim().toLowerCase(java.util.Locale.ROOT);
        java.util.Comparator<School> order = switch (sort == null ? "name" : sort) {
            case "newest" -> java.util.Comparator.comparing(School::getCreatedAt, java.util.Comparator.nullsLast(java.util.Comparator.reverseOrder()));
            case "oldest" -> java.util.Comparator.comparing(School::getCreatedAt, java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder()));
            case "city" -> java.util.Comparator.comparing((School x) -> x.getCity() == null ? "" : x.getCity(), String.CASE_INSENSITIVE_ORDER)
                .thenComparing(School::getName, String.CASE_INSENSITIVE_ORDER);
            default -> java.util.Comparator.comparing(School::getName, String.CASE_INSENSITIVE_ORDER);
        };
        List<School> all = schoolRepository.findAllWithSubscriptionPlan().stream()
            .filter(x -> visible.map(v -> v.contains(x.getId())).orElse(true))
            .filter(x -> status == null || x.getStatus() == status)
            .filter(x -> planId == null || (x.getSubscriptionPlan() != null && planId.equals(x.getSubscriptionPlan().getId())))
            .filter(x -> city == null || city.isBlank() || city.trim().equalsIgnoreCase(x.getCity()))
            .filter(x -> needle.isEmpty() || java.util.stream.Stream.of(x.getName(), x.getCode(), x.getCity(), x.getState(), x.getTerritory(),
                    x.getOwnerName(), x.getPrincipalName(), x.getAdminEmail())
                .anyMatch(v -> v != null && v.toLowerCase(java.util.Locale.ROOT).contains(needle)))
            .sorted(order)
            .toList();
        int sz = Math.max(1, Math.min(size, 100));
        int from = Math.min(Math.max(page, 0) * sz, all.size());
        List<SchoolDTO> pageItems = all.subList(from, Math.min(from + sz, all.size())).stream()
            .map(x -> mapToDTO(schoolRepository.findByIdWithPlanAndDomains(x.getId()).orElse(x))).toList();
        return new org.springframework.data.domain.PageImpl<>(pageItems, org.springframework.data.domain.PageRequest.of(Math.max(page, 0), sz), all.size());
    }

    /** Counts by status and the cities and plans in use, for the list's filters. */
    @Transactional(readOnly = true)
    public java.util.Map<String, Object> facets(java.util.Optional<java.util.Set<UUID>> visible) {
        List<School> all = schoolRepository.findAllWithSubscriptionPlan().stream()
            .filter(x -> visible.map(v -> v.contains(x.getId())).orElse(true)).toList();
        java.util.Map<String, Long> byStatus = new java.util.LinkedHashMap<>();
        for (SchoolStatus st : SchoolStatus.values()) byStatus.put(st.name(), all.stream().filter(x -> x.getStatus() == st).count());
        java.util.Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("total", all.size());
        out.put("byStatus", byStatus);
        out.put("cities", all.stream().map(School::getCity).filter(c -> c != null && !c.isBlank()).distinct().sorted(String.CASE_INSENSITIVE_ORDER).toList());
        out.put("plans", all.stream().map(School::getSubscriptionPlan).filter(java.util.Objects::nonNull)
            .collect(java.util.stream.Collectors.toMap(SubscriptionPlan::getId, SubscriptionPlan::getPlanName, (a, b) -> a, java.util.LinkedHashMap::new))
            .entrySet().stream().map(e -> java.util.Map.of("planId", e.getKey(), "planName", e.getValue())).toList());
        out.put("statusMeaning", com.mgps.school.SchoolProfileRules.STATUS_MEANING);
        return out;
    }

    /**
     * Get schools by status
     */
    @Transactional(readOnly = true)
    public Page<SchoolDTO> getSchoolsByStatus(SchoolStatus status, Pageable pageable) {
        return schoolRepository.findByStatus(status, pageable)
            .map(this::mapToDTO);
    }
    
    /**
     * Change only the school's brand colour. School admins may call this for their own school,
     * so it always reads/writes the master schools table regardless of the caller's tenant.
     * Returns the stored colour (null = default theme).
     */
    public String updateThemeColor(UUID schoolId, String themeColor) {
        String normalized = normalizeThemeColor(themeColor);
        School saved = tenantExecutionService.inMaster(() -> {
            School school = schoolRepository.findByIdWithSubscriptionPlan(schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("School not found"));
            school.setThemeColor(normalized);
            schoolRepository.save(school);
            return school;
        });
        tenantSchoolDataService.synchronizeSnapshot(saved);
        log.info("School {} theme colour set to {}", schoolId, normalized == null ? "default" : normalized);
        return normalized;
    }

    /**
     * Update school details
     */
    public SchoolDTO updateSchool(UUID schoolId, SchoolUpdateDTO dto) {
        log.info("Updating school: {}", schoolId);
        
        School school = schoolRepository.findById(schoolId)
            .orElseThrow(() -> new ResourceNotFoundException("School not found"));
        
        if (dto.getName() != null) school.setName(dto.getName());
        if (dto.getAdminPhone() != null) school.setAdminPhone(dto.getAdminPhone());
        if (dto.getAddress() != null) school.setAddress(dto.getAddress());
        if (dto.getCity() != null) school.setCity(dto.getCity());
        if (dto.getState() != null) school.setState(dto.getState());
        if (dto.getPostalCode() != null) school.setPostalCode(dto.getPostalCode());
        if (dto.getLogoUrl() != null) {
            school.setLogoUrl(FileStorageService.isDataUrl(dto.getLogoUrl())
                ? fileStorageService.storeDataUrl(schoolId, "logos", dto.getLogoUrl())
                : dto.getLogoUrl());
        }
        if (dto.getSubscriptionPlanId() != null) {
            SubscriptionPlan plan = subscriptionPlanRepository.findById(dto.getSubscriptionPlanId())
                .orElseThrow(() -> new ResourceNotFoundException("Subscription plan not found"));
            school.setSubscriptionPlan(plan);
        }
        if (dto.getThemeColor() != null) {
            // An empty value resets the school to the default theme.
            school.setThemeColor(normalizeThemeColor(dto.getThemeColor()));
        }
        profileService.apply(school, dto.getProfile(), false);
        
        School updated = schoolRepository.save(school);
        School snapshotSchool = schoolRepository.findByIdWithSubscriptionPlan(schoolId).orElse(updated);
        tenantSchoolDataService.synchronizeSnapshot(snapshotSchool);
        log.info("School updated successfully: {}", schoolId);
        
        // No surrounding transaction here, so reload with plan + domains to avoid lazy-loading errors.
        return mapToDTO(schoolRepository.findByIdWithPlanAndDomains(schoolId).orElse(updated));
    }
    
    /**
     * Change school status (activate/deactivate/suspend)
     */
    public SchoolDTO changeStatus(UUID schoolId, SchoolStatus newStatus) {
        return changeStatus(schoolId, newStatus, null, null);
    }

    /** Suspending or closing needs a reason; it is kept on the branch and in the audit log (#43). */
    public SchoolDTO changeStatus(UUID schoolId, SchoolStatus newStatus, String reason, String byName) {
        log.info("Changing school status to {}: {}", newStatus, schoolId);
        if (newStatus == null) throw new com.mgps.common.exception.BusinessLogicException("Choose a status");
        
        School school = schoolRepository.findById(schoolId)
            .orElseThrow(() -> new ResourceNotFoundException("School not found"));
        SchoolStatus before = school.getStatus();
        if (before == newStatus) throw new com.mgps.common.exception.BusinessLogicException("The branch is already " + newStatus.name().toLowerCase());
        String why = com.mgps.school.SchoolProfileRules.statusReason(newStatus.name(), reason);
        
        school.setStatus(newStatus);
        school.setStatusReason(why);
        school.setStatusChangedAt(java.time.LocalDateTime.now());
        school.setStatusChangedBy(byName);
        School updated = schoolRepository.save(school);
        if (accessGate != null) accessGate.forget(schoolId);
        if (activityLog != null) {
            try {
                java.util.Map<String, Object> d = new java.util.HashMap<>();
                d.put("from", String.valueOf(before));
                d.put("to", newStatus.name());
                if (why != null) d.put("reason", why);
                activityLog.recordByCurrentUser(schoolId, "SCHOOL_STATUS_CHANGED", "SCHOOL", schoolId, d);
            } catch (RuntimeException ignored) { }
        }
        School snapshotSchool = schoolRepository.findByIdWithSubscriptionPlan(schoolId).orElse(updated);
        tenantSchoolDataService.synchronizeSnapshot(snapshotSchool);
        
        log.info("School status changed: {} -> {}", schoolId, newStatus);
        
        return mapToDTO(schoolRepository.findByIdWithPlanAndDomains(schoolId).orElse(updated));
    }
    
    /**
     * Get school by database name (internal use)
     */
    @Transactional(readOnly = true)
    public School getSchoolByDatabaseName(String databaseName) {
        return schoolRepository.findByDatabaseName(databaseName)
            .orElseThrow(() -> new ResourceNotFoundException("School not found"));
    }

    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    public TenantSchoolDataService.TenantSchoolOverview getTenantOverview(UUID schoolId) {
        School school = schoolRepository.findByIdWithSubscriptionPlan(schoolId)
            .orElseThrow(() -> new ResourceNotFoundException("School not found"));
        return tenantSchoolDataService.getOverview(school);
    }
    
    /**
     * Map School entity to SchoolDTO
     */
    private SchoolDTO mapToDTO(School school) {
        List<SchoolDomainDTO> domains = school.getDomains() == null
            ? new ArrayList<>()
            : school.getDomains().stream()
                .map(this::mapDomainToDTO)
                .collect(Collectors.toList());
        
        SubscriptionPlanDTO planDTO = null;
        if (school.getSubscriptionPlan() != null) {
            planDTO = mapPlanToDTO(school.getSubscriptionPlan());
        }
        
        SchoolDTO result = SchoolDTO.builder()
            .schoolId(school.getId())
            .name(school.getName())
            .adminEmail(school.getAdminEmail())
            .adminPhone(school.getAdminPhone())
            .address(school.getAddress())
            .city(school.getCity())
            .state(school.getState())
            .postalCode(school.getPostalCode())
            .logoUrl(school.getLogoUrl())
            .databaseName(school.getDatabaseName())
            .status(school.getStatus())
            .domains(domains)
            .subscriptionPlan(planDTO)
            .createdAt(school.getCreatedAt())
            .updatedAt(school.getUpdatedAt())
            .build();
        result.setThemeColor(school.getThemeColor());
        result.setProfile(SchoolProfileService.toProfile(school));
        return result;
    }

    private static final java.util.regex.Pattern HEX_COLOR = java.util.regex.Pattern.compile("^#?([0-9a-fA-F]{6})$");

    /** Accepts "#1a7f5a" or "1A7F5A"; blank means "use the default theme". */
    static String normalizeThemeColor(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        java.util.regex.Matcher m = HEX_COLOR.matcher(value.trim());
        if (!m.matches()) {
            throw new IllegalArgumentException("Theme colour must be a hex colour like #1A7F5A");
        }
        return "#" + m.group(1).toUpperCase();
    }
    
    /**
     * Map SchoolDomain to SchoolDomainDTO
     */
    private SchoolDomainDTO mapDomainToDTO(SchoolDomain domain) {
        return SchoolDomainDTO.builder()
            .domainId(domain.getId())
            .domainName(domain.getDomainName())
            .isPrimary(domain.getIsPrimary())
            .isActive(domain.getIsActive())
            .createdAt(domain.getCreatedAt())
            .build();
    }
    
    /**
     * Map SubscriptionPlan to SubscriptionPlanDTO
     */
    private SubscriptionPlanDTO mapPlanToDTO(SubscriptionPlan plan) {
        return SubscriptionPlanDTO.builder()
            .planId(plan.getId())
            .planName(plan.getPlanName())
            .description(plan.getDescription())
            .maxStudents(plan.getMaxStudents())
            .maxStaff(plan.getMaxStaff())
            .maxUsers(plan.getMaxUsers())
            .monthlyPrice(plan.getMonthlyPrice() != null ? plan.getMonthlyPrice().toPlainString() : null)
            .isActive(plan.getIsActive())
            .build();
    }
    
    /**
     * Generate database name for school
     */
    private String generateDatabaseName(String schoolName, String city, String postalCode) {
        return TenantNamingUtil.generateDatabaseName(schoolName, city, postalCode);
    }
    
    /**
     * Generate primary domain for school
     * Format: {school-name-slug}.smsapp.com
     */
    private String generatePrimaryDomain(String schoolName) {
        // Normalize to ASCII, convert to lowercase, replace spaces with hyphens
        String normalized = Normalizer
            .normalize(schoolName, Normalizer.Form.NFD)
            .replaceAll("[^\\p{ASCII}]", "")
            .toLowerCase()
            .replaceAll("\\s+", "-")
            .replaceAll("[^a-z0-9-]", "");
        
        return normalized + ".smsapp.com";
    }
}
