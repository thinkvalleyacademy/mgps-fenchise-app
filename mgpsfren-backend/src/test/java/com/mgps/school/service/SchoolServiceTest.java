package com.mgps.school.service;

import com.mgps.common.exception.DuplicateResourceException;
import com.mgps.common.exception.ResourceNotFoundException;
import com.mgps.school.dto.SchoolCreatedDTO;
import com.mgps.school.dto.SchoolRegistrationDTO;
import com.mgps.school.dto.SchoolDTO;
import com.mgps.school.dto.SchoolUpdateDTO;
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
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Unit tests for SchoolService
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("SchoolService Tests")
class SchoolServiceTest {
    
    @Mock
    private SchoolRepository schoolRepository;
    
    @Mock
    private SchoolDomainRepository schoolDomainRepository;
    
    @Mock
    private SubscriptionPlanRepository subscriptionPlanRepository;
    
    @Mock
    private DatabaseProvisioningService databaseProvisioningService;
    
    @Mock
    private DomainMappingService domainMappingService;
    
    @Mock
    private RoutingDataSource routingDataSource;

    @Mock
    private TenantSchoolDataService tenantSchoolDataService;

    @Mock
    private FileStorageService fileStorageService;

    @Mock
    private SchoolProfileService profileService;

    @InjectMocks
    private SchoolService schoolService;
    
    private SchoolRegistrationDTO registrationDTO;
    private SubscriptionPlan subscriptionPlan;
    private School school;
    private UUID schoolId;
    
    @BeforeEach
    void setUp() {
        schoolId = UUID.randomUUID();
        
        // Setup subscription plan
        subscriptionPlan = SubscriptionPlan.builder()
            .id(UUID.randomUUID())
            .planName("Standard")
            .maxStudents(500)
            .maxStaff(50)
            .maxUsers(550)
            .monthlyPrice(new BigDecimal("5000"))
            .isActive(true)
            .build();
        
        // Setup registration DTO
        registrationDTO = SchoolRegistrationDTO.builder()
            .name("Test School")
            .adminEmail("admin@testschool.com")
            .adminPhone("+91-1234567890")
            .address("123 Test Street")
            .city("Bangalore")
            .state("Karnataka")
            .postalCode("560001")
            .logoUrl("data:image/png;base64,test")
            .subscriptionPlanId(subscriptionPlan.getId())
            .build();
        
        // Setup school entity
        school = School.builder()
            .id(schoolId)
            .name(registrationDTO.getName())
            .adminEmail(registrationDTO.getAdminEmail())
            .adminPhone(registrationDTO.getAdminPhone())
            .address(registrationDTO.getAddress())
            .city(registrationDTO.getCity())
            .state(registrationDTO.getState())
            .postalCode(registrationDTO.getPostalCode())
            .logoUrl(registrationDTO.getLogoUrl())
            .subscriptionPlan(subscriptionPlan)
            .status(SchoolStatus.ACTIVE)
            .databaseName("school_testdb_db")
            .createdAt(LocalDateTime.now())
            .updatedAt(LocalDateTime.now())
            .build();
    }
    
    @Test
    @DisplayName("Should register school successfully")
    void testRegisterSchoolSuccess() {
        // Arrange
        when(schoolRepository.existsByAdminEmail(registrationDTO.getAdminEmail())).thenReturn(false);
        when(subscriptionPlanRepository.findById(registrationDTO.getSubscriptionPlanId()))
            .thenReturn(Optional.of(subscriptionPlan));
        when(schoolRepository.save(any(School.class))).thenReturn(school);
        when(domainMappingService.createPrimaryDomain(any(School.class), anyString()))
            .thenReturn(SchoolDomain.builder()
                .id(UUID.randomUUID())
                .domainName("test-school.smsapp.com")
                .isPrimary(true)
                .isActive(true)
                .build());
        when(fileStorageService.storeDataUrl(any(UUID.class), any(String.class), any(String.class)))
            .thenReturn("/files/school/logos/test.png");

        // Act
        SchoolCreatedDTO result = schoolService.registerSchool(registrationDTO);
        
        // Assert
        assertThat(result).isNotNull();
        assertThat(result.getSchoolId()).isEqualTo(schoolId);
        assertThat(result.getName()).isEqualTo(registrationDTO.getName());
        assertThat(result.getStatus()).isEqualTo(SchoolStatus.ACTIVE);
        assertThat(result.getAdminUrl()).contains("smsapp.com");
        
        verify(schoolRepository).existsByAdminEmail(registrationDTO.getAdminEmail());
        verify(subscriptionPlanRepository).findById(registrationDTO.getSubscriptionPlanId());
        verify(schoolRepository).save(any(School.class));
        verify(databaseProvisioningService).provisionDatabase(any(School.class));
    }
    
    @Test
    @DisplayName("Should throw exception when email already exists")
    void testRegisterSchoolDuplicateEmail() {
        // Arrange
        when(schoolRepository.existsByAdminEmail(registrationDTO.getAdminEmail())).thenReturn(true);
        
        // Act & Assert
        assertThatThrownBy(() -> schoolService.registerSchool(registrationDTO))
            .isInstanceOf(DuplicateResourceException.class)
            .hasMessage("School with this email already exists");
        
        verify(schoolRepository).existsByAdminEmail(registrationDTO.getAdminEmail());
        verify(schoolRepository, never()).save(any(School.class));
    }
    
    @Test
    @DisplayName("Should throw exception when subscription plan not found")
    void testRegisterSchoolInvalidPlan() {
        // Arrange
        when(schoolRepository.existsByAdminEmail(registrationDTO.getAdminEmail())).thenReturn(false);
        when(subscriptionPlanRepository.findById(registrationDTO.getSubscriptionPlanId()))
            .thenReturn(Optional.empty());
        
        // Act & Assert
        assertThatThrownBy(() -> schoolService.registerSchool(registrationDTO))
            .isInstanceOf(ResourceNotFoundException.class)
            .hasMessage("Subscription plan not found");
        
        verify(schoolRepository, never()).save(any(School.class));
    }
    
    @Test
    @DisplayName("Should use the free plan when no subscription plan is provided")
    void testRegisterSchoolUsesFreePlanByDefault() {
        // Arrange
        SchoolRegistrationDTO freePlanDto = SchoolRegistrationDTO.builder()
            .name("Free School")
            .adminEmail("free@example.com")
            .adminPhone("+91-9876543210")
            .address("456 Free Street")
            .city("Bangalore")
            .state("Karnataka")
            .postalCode("560002")
            .logoUrl("data:image/png;base64,test")
            .build();

        SubscriptionPlan freePlan = SubscriptionPlan.builder()
            .id(UUID.randomUUID())
            .planName("FREE")
            .maxStudents(100)
            .maxStaff(10)
            .maxUsers(100)
            .monthlyPrice(new BigDecimal("0.00"))
            .isActive(true)
            .build();

        School freeSchool = School.builder()
            .id(UUID.randomUUID())
            .name(freePlanDto.getName())
            .adminEmail(freePlanDto.getAdminEmail())
            .subscriptionPlan(freePlan)
            .status(SchoolStatus.ACTIVE)
            .databaseName("school_free_db")
            .build();

        when(schoolRepository.existsByAdminEmail(freePlanDto.getAdminEmail())).thenReturn(false);
        when(subscriptionPlanRepository.findByPlanName("FREE")).thenReturn(Optional.of(freePlan));
        when(schoolRepository.save(any(School.class))).thenReturn(freeSchool);
        when(domainMappingService.createPrimaryDomain(any(School.class), anyString()))
            .thenReturn(SchoolDomain.builder()
                .id(UUID.randomUUID())
                .domainName("free-school.smsapp.com")
                .isPrimary(true)
                .isActive(true)
                .build());
        when(fileStorageService.storeDataUrl(any(UUID.class), any(String.class), any(String.class)))
            .thenReturn("/files/school/logos/test.png");

        // Act
        SchoolCreatedDTO result = schoolService.registerSchool(freePlanDto);

        // Assert
        assertThat(result).isNotNull();
        assertThat(result.getName()).isEqualTo("Free School");

        verify(subscriptionPlanRepository).findByPlanName("FREE");
        verify(subscriptionPlanRepository, never()).findByPlanName("BASIC");
        verify(schoolRepository).save(any(School.class));
    }

    @Test
    @DisplayName("Should rollback school creation when database provisioning fails")
    void testRegisterSchoolProvisioningFailure() {
        // Arrange
        when(schoolRepository.existsByAdminEmail(registrationDTO.getAdminEmail())).thenReturn(false);
        when(subscriptionPlanRepository.findById(registrationDTO.getSubscriptionPlanId()))
            .thenReturn(Optional.of(subscriptionPlan));
        when(schoolRepository.save(any(School.class))).thenReturn(school);
        when(fileStorageService.storeDataUrl(any(UUID.class), any(String.class), any(String.class)))
            .thenReturn("/files/school/logos/test.png");
        doThrow(new RuntimeException("Database creation failed"))
            .when(databaseProvisioningService).provisionDatabase(any(School.class));
        
        // Act & Assert
        assertThatThrownBy(() -> schoolService.registerSchool(registrationDTO))
            .isInstanceOf(DatabaseProvisioningException.class);
        
        verify(schoolRepository).delete(school);
    }
    
    @Test
    @DisplayName("Should get school by ID")
    void testGetSchoolById() {
        // Arrange
        when(schoolRepository.findById(schoolId)).thenReturn(Optional.of(school));
        
        // Act
        SchoolDTO result = schoolService.getSchoolById(schoolId);
        
        // Assert
        assertThat(result).isNotNull();
        assertThat(result.getSchoolId()).isEqualTo(schoolId);
        assertThat(result.getName()).isEqualTo(school.getName());
        assertThat(result.getAdminEmail()).isEqualTo(school.getAdminEmail());
        
        verify(schoolRepository).findById(schoolId);
    }
    
    @Test
    @DisplayName("Should throw exception when school not found")
    void testGetSchoolByIdNotFound() {
        // Arrange
        when(schoolRepository.findById(schoolId)).thenReturn(Optional.empty());
        
        // Act & Assert
        assertThatThrownBy(() -> schoolService.getSchoolById(schoolId))
            .isInstanceOf(ResourceNotFoundException.class)
            .hasMessage("School not found");
        
        verify(schoolRepository).findById(schoolId);
    }
    
    @Test
    @DisplayName("Should update school successfully")
    void testUpdateSchoolSuccess() {
        // Arrange
        SchoolUpdateDTO updateDTO = SchoolUpdateDTO.builder()
            .name("Updated School Name")
            .city("Mumbai")
            .build();
        
        School updatedSchool = School.builder()
            .id(schoolId)
            .name("Updated School Name")
            .adminEmail(school.getAdminEmail())
            .city("Mumbai")
            .status(SchoolStatus.ACTIVE)
            .createdAt(school.getCreatedAt())
            .updatedAt(LocalDateTime.now())
            .build();
        
        when(schoolRepository.findById(schoolId)).thenReturn(Optional.of(school));
        when(schoolRepository.save(any(School.class))).thenReturn(updatedSchool);
        when(schoolRepository.findByIdWithSubscriptionPlan(schoolId)).thenReturn(Optional.of(updatedSchool));
        
        // Act
        SchoolDTO result = schoolService.updateSchool(schoolId, updateDTO);
        
        // Assert
        assertThat(result).isNotNull();
        assertThat(result.getName()).isEqualTo("Updated School Name");
        assertThat(result.getCity()).isEqualTo("Mumbai");
        
        verify(schoolRepository).findById(schoolId);
        verify(schoolRepository).findByIdWithSubscriptionPlan(schoolId);
        verify(schoolRepository).save(any(School.class));
    }
    
    @Test
    @DisplayName("Should update the subscription plan when provided")
    void testUpdateSchoolSubscriptionPlan() {
        // Arrange
        UUID newPlanId = UUID.randomUUID();
        SubscriptionPlan newPlan = SubscriptionPlan.builder()
            .id(newPlanId)
            .planName("FREE")
            .maxStudents(100)
            .maxStaff(10)
            .maxUsers(100)
            .monthlyPrice(new BigDecimal("0.00"))
            .isActive(true)
            .build();

        SchoolUpdateDTO updateDTO = new SchoolUpdateDTO();
        updateDTO.setSubscriptionPlanId(newPlanId);

        when(schoolRepository.findById(schoolId)).thenReturn(Optional.of(school));
        when(subscriptionPlanRepository.findById(newPlanId)).thenReturn(Optional.of(newPlan));
        when(schoolRepository.save(any(School.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(schoolRepository.findByIdWithSubscriptionPlan(schoolId)).thenReturn(Optional.of(school));

        // Act
        SchoolDTO result = schoolService.updateSchool(schoolId, updateDTO);

        // Assert
        assertThat(result).isNotNull();
        assertThat(result.getSubscriptionPlan()).isNotNull();
        assertThat(result.getSubscriptionPlan().getPlanName()).isEqualTo("FREE");

        verify(subscriptionPlanRepository).findById(newPlanId);
    }

    @Test
    @DisplayName("Should change school status")
    void testChangeSchoolStatus() {
        // Arrange
        School suspendedSchool = School.builder()
            .id(schoolId)
            .name(school.getName())
            .status(SchoolStatus.SUSPENDED)
            .build();
        
        when(schoolRepository.findById(schoolId)).thenReturn(Optional.of(school));
        when(schoolRepository.save(any(School.class))).thenReturn(suspendedSchool);
        when(schoolRepository.findByIdWithSubscriptionPlan(schoolId)).thenReturn(Optional.of(suspendedSchool));
        
        // Act
        SchoolDTO result = schoolService.changeStatus(schoolId, SchoolStatus.SUSPENDED, "Franchise fees unpaid", "Head office");
        
        // Assert
        assertThat(result).isNotNull();
        assertThat(result.getStatus()).isEqualTo(SchoolStatus.SUSPENDED);
        
        verify(schoolRepository).findById(schoolId);
        verify(schoolRepository).findByIdWithSubscriptionPlan(schoolId);
        verify(schoolRepository).save(any(School.class));
    }

    @org.junit.jupiter.api.Test
    void themeColorIsNormalisedOrRejected() {
        org.assertj.core.api.Assertions.assertThat(SchoolService.normalizeThemeColor("1a7f5a")).isEqualTo("#1A7F5A");
        org.assertj.core.api.Assertions.assertThat(SchoolService.normalizeThemeColor(" #c0392b ")).isEqualTo("#C0392B");
        org.assertj.core.api.Assertions.assertThat(SchoolService.normalizeThemeColor("")).isNull();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> SchoolService.normalizeThemeColor("red; background:url(x)"))
            .isInstanceOf(IllegalArgumentException.class);
    }
}
