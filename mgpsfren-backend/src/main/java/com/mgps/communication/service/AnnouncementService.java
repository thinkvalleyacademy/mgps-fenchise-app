package com.mgps.communication.service;

import com.mgps.common.exception.BusinessLogicException;
import com.mgps.common.exception.ResourceNotFoundException;
import com.mgps.communication.dto.CommunicationDtos.AnnouncementRequest;
import com.mgps.communication.dto.CommunicationDtos.AnnouncementResponse;
import com.mgps.communication.entity.Announcement;
import com.mgps.communication.repository.AnnouncementRepository;
import com.mgps.tenant.TenantGuard;
import com.mgps.user.entity.AppUser;
import com.mgps.user.repository.AppUserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@Transactional
public class AnnouncementService {
    /** Every delete lands in the audit log (who, what, when). Optional so plain unit tests can build the service. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.mgps.audit.ActivityLogService auditLog;

    private void auditDelete(java.util.UUID schoolId, String action, String entityType, java.util.UUID id, java.util.Map<String, ?> details) {
        if (auditLog == null) return;
        try {
            auditLog.recordByCurrentUser(schoolId, action, entityType, id, details);
        } catch (RuntimeException ignored) {
            // The delete itself has happened; a logging failure must not undo it.
        }
    }


    private final AnnouncementRepository announcementRepository;
    private final AppUserRepository appUserRepository;
    private final NotificationService notificationService;
    private final TenantGuard tenantGuard;

    /** Optional so plain unit tests can build the service without it; always present at runtime. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.mgps.access.AccessScopeService accessScope;

    public AnnouncementService(AnnouncementRepository announcementRepository, AppUserRepository appUserRepository,
                               NotificationService notificationService) {
        this(announcementRepository, appUserRepository, notificationService, null);
    }

    @Autowired
    public AnnouncementService(AnnouncementRepository announcementRepository, AppUserRepository appUserRepository,
                               NotificationService notificationService, TenantGuard tenantGuard) {
        this.announcementRepository = announcementRepository;
        this.appUserRepository = appUserRepository;
        this.notificationService = notificationService;
        this.tenantGuard = tenantGuard != null ? tenantGuard : new TenantGuard();
    }

    public AnnouncementResponse createAnnouncement(AnnouncementRequest request, UUID createdBy) {
        if (request.getSchoolId() == null || request.getTitle() == null || request.getBody() == null) {
            throw new BusinessLogicException("schoolId, title and body are required");
        }
        tenantGuard.assertSchoolAccessible(request.getSchoolId());
        if (accessScope != null) {
            com.mgps.access.AccessScopeService.Scope scope = accessScope.currentScope();
            // Teachers post to their own classes only; the whole-school board is for admins.
            if (!scope.unrestricted()) {
                if (request.getClassId() == null) {
                    throw new BusinessLogicException("Choose one of your classes. School-wide announcements are posted by the school admin.");
                }
                if (!scope.canSeeClass(request.getClassId())) {
                    throw new BusinessLogicException("You can post only to classes assigned to you.");
                }
            }
        }

        Announcement announcement = new Announcement(
            UUID.randomUUID(),
            request.getSchoolId(),
            request.getTitle(),
            request.getBody(),
            request.getAudienceRole(),
            request.getClassId(),
            createdBy,
            request.getExpiresAt()
        );
        Announcement saved = announcementRepository.save(announcement);

        fanOutNotifications(saved);

        return map(saved);
    }

    public List<AnnouncementResponse> getAnnouncements(UUID schoolId) {
        tenantGuard.assertSchoolAccessible(schoolId);
        LocalDateTime now = LocalDateTime.now();
        return announcementRepository.findBySchoolIdOrderByCreatedAtDesc(schoolId).stream()
            .filter(a -> a.getExpiresAt() == null || a.getExpiresAt().isAfter(now))
            .filter(this::isAddressedToCaller)
            .map(this::map)
            .collect(Collectors.toList());
    }

    public void deleteAnnouncement(UUID announcementId) {
        Announcement announcement = getEntity(announcementId);
        tenantGuard.assertSchoolAccessible(announcement.getSchoolId());
        if (accessScope != null && !accessScope.currentScope().unrestricted()
            && !java.util.Objects.equals(accessScope.currentUserId(), announcement.getCreatedBy())) {
            throw new BusinessLogicException("You can delete only announcements you posted.");
        }
        announcementRepository.deleteById(announcementId);
        auditDelete(announcement.getSchoolId(), "ANNOUNCEMENT_DELETED", "ANNOUNCEMENT", announcementId,
            java.util.Map.of("title", String.valueOf(announcement.getTitle())));
    }

    /**
     * School-wide roles see the whole board. Teachers and parents see announcements for
     * everyone or for their own role, and class-targeted ones only for their classes.
     */
    private boolean isAddressedToCaller(Announcement announcement) {
        if (accessScope == null) {
            return true;
        }
        com.mgps.access.AccessScopeService.Scope scope = accessScope.currentScope();
        if (scope.unrestricted()) {
            return true;
        }
        if (announcement.getAudienceRole() != null && !scope.hasRole(announcement.getAudienceRole())) {
            return false;
        }
        return announcement.getClassId() == null || scope.canSeeClass(announcement.getClassId());
    }

    private Announcement getEntity(UUID announcementId) {
        return announcementRepository.findById(announcementId)
            .orElseThrow(() -> new ResourceNotFoundException("Announcement not found"));
    }

    /**
     * Every announcement drops a copy into the in-app inbox of each matching
     * recipient — school-wide when {@code audienceRole} is null, role-scoped
     * otherwise. When {@code classId} is set, teachers and parents are notified only
     * if they are assigned to that class or have a child in it.
     */
    private void fanOutNotifications(Announcement announcement) {
        List<AppUser> recipients = announcement.getAudienceRole() != null
            ? appUserRepository.findBySchoolIdAndRole(announcement.getSchoolId(), announcement.getAudienceRole())
            : appUserRepository.findBySchoolId(announcement.getSchoolId());

        java.util.Set<UUID> linkedToClass = announcement.getClassId() != null && accessScope != null
            ? accessScope.usersLinkedToClass(announcement.getClassId())
            : null;

        for (AppUser recipient : recipients) {
            if (recipient.getId().equals(announcement.getCreatedBy())) {
                continue;
            }
            // Class-targeted: teachers and parents only if linked to that class.
            if (linkedToClass != null
                && com.mgps.access.AccessScopeService.isScopedUser(recipient.getRoles())
                && !linkedToClass.contains(recipient.getId())) {
                continue;
            }
            notificationService.notify(new NotificationMessage(
                announcement.getSchoolId(),
                recipient.getId(),
                announcement.getTitle(),
                announcement.getBody(),
                "ANNOUNCEMENT"
            ));
        }
    }

    private AnnouncementResponse map(Announcement announcement) {
        AnnouncementResponse response = new AnnouncementResponse();
        response.setAnnouncementId(announcement.getId());
        response.setSchoolId(announcement.getSchoolId());
        response.setTitle(announcement.getTitle());
        response.setBody(announcement.getBody());
        response.setAudienceRole(announcement.getAudienceRole());
        response.setClassId(announcement.getClassId());
        response.setCreatedBy(announcement.getCreatedBy());
        response.setExpiresAt(announcement.getExpiresAt());
        response.setCreatedAt(announcement.getCreatedAt());
        response.setUpdatedAt(announcement.getUpdatedAt());
        return response;
    }
}
