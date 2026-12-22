package com.mgps.communication.service;

import com.mgps.access.AccessScopeService;
import com.mgps.common.exception.BusinessLogicException;
import com.mgps.common.exception.ResourceNotFoundException;
import com.mgps.communication.dto.CommunicationDtos.AnnouncementRequest;
import com.mgps.communication.dto.CommunicationDtos.AnnouncementResponse;
import com.mgps.communication.dto.CommunicationDtos.Attachment;
import com.mgps.communication.dto.CommunicationDtos.Reader;
import com.mgps.communication.dto.CommunicationDtos.StatusChange;
import com.mgps.communication.entity.Announcement;
import com.mgps.communication.entity.Notification;
import com.mgps.communication.repository.AnnouncementRepository;
import com.mgps.communication.repository.NotificationRepository;
import com.mgps.storage.FileStorageService;
import com.mgps.tenant.TenantGuard;
import com.mgps.user.entity.AppUser;
import com.mgps.user.repository.AppUserRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The notice board. A notice can carry a Hindi version, one attachment, a send time, an
 * end date and a pin; its author (or school-wide staff) can edit, archive or delete it.
 * Each recipient gets one inbox copy tied to the notice, which is how the board knows
 * who has read it.
 */
@Service
@Transactional
public class AnnouncementService {

    /** Private file category: never served by the public /files endpoint. */
    public static final String FILE_CATEGORY = "message-files";
    static final Set<String> ATTACHMENT_TYPES = Set.of("image/png", "image/jpeg", "image/gif", "image/webp", "application/pdf");
    static final String BOARD_LINK = "/communication/board";

    /** Every delete lands in the audit log (who, what, when). Optional so plain unit tests can build the service. */
    @Autowired(required = false)
    private com.mgps.audit.ActivityLogService auditLog;

    private void audit(UUID schoolId, String action, UUID id, Map<String, ?> details) {
        if (auditLog == null) return;
        try {
            auditLog.recordByCurrentUser(schoolId, action, "ANNOUNCEMENT", id, details);
        } catch (RuntimeException ignored) {
            // The change itself has happened; a logging failure must not undo it.
        }
    }

    private final AnnouncementRepository announcementRepository;
    private final AppUserRepository appUserRepository;
    private final NotificationService notificationService;
    private final TenantGuard tenantGuard;

    /** Optional so plain unit tests can build the service without them; always present at runtime. */
    @Autowired(required = false)
    private AccessScopeService accessScope;
    @Autowired(required = false)
    private NotificationRepository notificationRepository;
    @Autowired(required = false)
    private FileStorageService files;
    @Autowired(required = false)
    private ObjectProvider<com.mgps.account.AccountService> accounts;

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

    // ---------------------------------------------------------------- posting

    public AnnouncementResponse createAnnouncement(AnnouncementRequest request, UUID createdBy) {
        if (request.getSchoolId() == null || isBlank(request.getTitle()) || isBlank(request.getBody())) {
            throw new BusinessLogicException("schoolId, title and body are required");
        }
        tenantGuard.assertSchoolAccessible(request.getSchoolId());
        checkAudience(request.getClassId());
        LocalDateTime now = LocalDateTime.now();
        if (request.getExpiresAt() != null && !request.getExpiresAt().isAfter(now)) {
            throw new BusinessLogicException("The end date has already passed.");
        }
        boolean later = request.getPublishAt() != null && request.getPublishAt().isAfter(now);
        if (later && request.getExpiresAt() != null && !request.getExpiresAt().isAfter(request.getPublishAt())) {
            throw new BusinessLogicException("The notice would end before it is sent.");
        }

        Announcement announcement = new Announcement(UUID.randomUUID(), request.getSchoolId(), request.getTitle().trim(),
            request.getBody().trim(), request.getAudienceRole(), request.getClassId(), createdBy, request.getExpiresAt());
        announcement.setTitleHi(trimToNull(request.getTitleHi()));
        announcement.setBodyHi(trimToNull(request.getBodyHi()));
        announcement.setPinned(Boolean.TRUE.equals(request.getPinned()));
        announcement.setPublishAt(later ? request.getPublishAt() : null);
        announcement.setPublished(!later);
        storeAttachment(announcement, request.getAttachment());
        Announcement saved = announcementRepository.save(announcement);

        if (saved.isPublished()) {
            fanOutNotifications(saved);
        }
        return view(List.of(saved)).get(0);
    }

    /** Text, Hindi, end date, pin and attachment can change; the audience only until it is sent. */
    public AnnouncementResponse update(UUID announcementId, AnnouncementRequest request) {
        Announcement a = manageable(announcementId);
        if (isBlank(request.getTitle()) || isBlank(request.getBody())) {
            throw new BusinessLogicException("Title and message are required");
        }
        LocalDateTime now = LocalDateTime.now();
        if (!a.isPublished()) {
            checkAudience(request.getClassId());
            a.setAudienceRole(request.getAudienceRole());
            a.setClassId(request.getClassId());
            boolean later = request.getPublishAt() != null && request.getPublishAt().isAfter(now);
            a.setPublishAt(later ? request.getPublishAt() : null);
            a.setPublished(!later);
        } else {
            boolean audienceChanged = !Objects.equals(a.getAudienceRole(), request.getAudienceRole())
                || !Objects.equals(a.getClassId(), request.getClassId());
            if (audienceChanged && (request.getAudienceRole() != null || request.getClassId() != null)) {
                throw new BusinessLogicException("This notice has already been sent, so who it went to cannot change. Post a new one instead.");
            }
            a.setEditedAt(now);
        }
        a.setTitle(request.getTitle().trim());
        a.setBody(request.getBody().trim());
        a.setTitleHi(trimToNull(request.getTitleHi()));
        a.setBodyHi(trimToNull(request.getBodyHi()));
        a.setExpiresAt(request.getExpiresAt());
        if (request.getPinned() != null) a.setPinned(request.getPinned());
        if (Boolean.TRUE.equals(request.getRemoveAttachment())) {
            a.setAttachmentRef(null);
            a.setAttachmentName(null);
        }
        storeAttachment(a, request.getAttachment());
        boolean sendNow = a.isPublished() && notificationRepository != null && notificationRepository.findByAnnouncementId(a.getId()).isEmpty();
        Announcement saved = announcementRepository.save(a);
        if (sendNow) {
            fanOutNotifications(saved);
        } else if (notificationRepository != null) {
            // Inbox copies follow the edit (no new alert is sent).
            List<Notification> copies = notificationRepository.findByAnnouncementId(saved.getId());
            for (Notification n : copies) {
                String lang = languageOf(n.getRecipientUserId());
                n.setTitle(saved.titleFor(lang));
                n.setBody(saved.bodyFor(lang));
            }
            notificationRepository.saveAll(copies);
        }
        audit(saved.getSchoolId(), "ANNOUNCEMENT_EDITED", saved.getId(), Map.of("title", saved.getTitle()));
        return view(List.of(saved)).get(0);
    }

    public AnnouncementResponse setStatus(UUID announcementId, StatusChange change) {
        Announcement a = manageable(announcementId);
        if (change.pinned() != null) a.setPinned(change.pinned());
        if (change.archived() != null && change.archived() != a.isArchived()) {
            a.setArchived(change.archived());
            audit(a.getSchoolId(), change.archived() ? "ANNOUNCEMENT_ARCHIVED" : "ANNOUNCEMENT_RESTORED", a.getId(), Map.of("title", a.getTitle()));
        }
        return view(List.of(announcementRepository.save(a))).get(0);
    }

    public void deleteAnnouncement(UUID announcementId) {
        Announcement announcement = getEntity(announcementId);
        tenantGuard.assertSchoolAccessible(announcement.getSchoolId());
        if (accessScope != null && !accessScope.currentScope().unrestricted()
            && !Objects.equals(accessScope.currentUserId(), announcement.getCreatedBy())) {
            throw new BusinessLogicException("You can delete only announcements you posted.");
        }
        if (notificationRepository != null) notificationRepository.deleteByAnnouncement(announcementId);
        announcementRepository.deleteById(announcementId);
        audit(announcement.getSchoolId(), "ANNOUNCEMENT_DELETED", announcementId, Map.of("title", String.valueOf(announcement.getTitle())));
    }

    /** Sends scheduled notices whose time has come; run every minute for each school. */
    public int publishDue(LocalDateTime now) {
        List<Announcement> due = announcementRepository.findByPublishedFalseAndPublishAtLessThanEqual(now);
        for (Announcement a : due) {
            a.setPublished(true);
            announcementRepository.save(a);
            if (!a.isArchived()) fanOutNotifications(a);
        }
        return due.size();
    }

    // ---------------------------------------------------------------- reading

    public List<AnnouncementResponse> getAnnouncements(UUID schoolId) {
        return getAnnouncements(schoolId, "current");
    }

    /**
     * {@code current}: what is on the board now. {@code scheduled} and {@code archived}: the
     * notices the caller may manage that are waiting to go out or taken down.
     */
    public List<AnnouncementResponse> getAnnouncements(UUID schoolId, String view) {
        tenantGuard.assertSchoolAccessible(schoolId);
        LocalDateTime now = LocalDateTime.now();
        String which = view == null ? "current" : view;
        List<Announcement> list = announcementRepository.findBySchoolIdOrderByCreatedAtDesc(schoolId).stream()
            .filter(a -> switch (which) {
                case "scheduled" -> !a.isPublished() && !a.isArchived() && canManage(a);
                case "archived" -> a.isArchived() && canManage(a);
                default -> a.isPublished() && !a.isArchived()
                    && (a.getExpiresAt() == null || a.getExpiresAt().isAfter(now))
                    && (isAddressedToCaller(a) || canManage(a));
            })
            .sorted(Comparator.comparing(Announcement::isPinned).reversed()
                .thenComparing(a -> a.getPublishAt() != null ? a.getPublishAt() : a.getCreatedAt(), Comparator.nullsLast(Comparator.reverseOrder())))
            .toList();
        return view(list);
    }

    /** The caller opened the notice: their inbox copy counts as read. */
    public void markRead(UUID announcementId) {
        Announcement a = getEntity(announcementId);
        tenantGuard.assertSchoolAccessible(a.getSchoolId());
        UUID me = currentUserId();
        if (me != null && notificationRepository != null) {
            notificationRepository.markAnnouncementRead(me, announcementId);
        }
    }

    /** Everyone the notice went to, and whether they have opened it. For its author and school-wide staff. */
    @Transactional(readOnly = true)
    public List<Reader> readers(UUID announcementId) {
        Announcement a = manageable(announcementId);
        if (notificationRepository == null) return List.of();
        List<Notification> copies = notificationRepository.findByAnnouncementId(a.getId());
        Map<UUID, AppUser> users = appUserRepository.findAllById(copies.stream().map(Notification::getRecipientUserId).toList())
            .stream().collect(Collectors.toMap(AppUser::getId, Function.identity()));
        return copies.stream()
            .map(n -> {
                AppUser u = users.get(n.getRecipientUserId());
                return new Reader(n.getRecipientUserId(), u != null ? u.getDisplayName() : "Former user",
                    u != null && u.getRole() != null ? u.getRole().name() : null, n.isRead());
            })
            .sorted(Comparator.comparing(Reader::read).thenComparing(Reader::name, String.CASE_INSENSITIVE_ORDER))
            .toList();
    }

    /** The stored reference of the notice's file, for those it was sent to and those who manage it. */
    @Transactional(readOnly = true)
    public Announcement attachmentOf(UUID announcementId) {
        Announcement a = getEntity(announcementId);
        tenantGuard.assertSchoolAccessible(a.getSchoolId());
        if (a.getAttachmentRef() == null) throw new ResourceNotFoundException("This notice has no attachment");
        if (!canManage(a) && !(a.isPublished() && isAddressedToCaller(a))) {
            throw new org.springframework.security.access.AccessDeniedException("This notice was not sent to you");
        }
        return a;
    }

    // ---------------------------------------------------------------- helpers

    private List<AnnouncementResponse> view(List<Announcement> list) {
        if (list.isEmpty()) return List.of();
        List<UUID> ids = list.stream().map(Announcement::getId).toList();
        UUID me = currentUserId();
        Map<UUID, Boolean> mine = new HashMap<>();
        Map<UUID, int[]> counts = new HashMap<>();
        if (notificationRepository != null) {
            if (me != null) {
                notificationRepository.findByRecipientUserIdAndAnnouncementIdIn(me, ids)
                    .forEach(n -> mine.merge(n.getAnnouncementId(), n.isRead(), Boolean::logicalAnd));
            }
            List<UUID> managed = list.stream().filter(this::canManage).map(Announcement::getId).toList();
            if (!managed.isEmpty()) {
                for (Object[] row : notificationRepository.readCounts(managed)) {
                    counts.put((UUID) row[0], new int[]{((Number) row[1]).intValue(), row[2] == null ? 0 : ((Number) row[2]).intValue()});
                }
            }
        }
        Set<UUID> authorIds = list.stream().map(Announcement::getCreatedBy).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<UUID, String> authors = authorIds.isEmpty() ? Map.of() : appUserRepository.findAllById(authorIds).stream()
            .collect(Collectors.toMap(AppUser::getId, AppUser::getDisplayName, (x, y) -> x));
        return list.stream().map(a -> {
            AnnouncementResponse r = map(a);
            r.setRead(mine.get(a.getId()));
            r.setCreatedByName(a.getHoCircularId() != null ? "Head office" : authors.get(a.getCreatedBy()));
            boolean manage = canManage(a);
            r.setCanManage(manage);
            if (manage) {
                int[] c = counts.getOrDefault(a.getId(), new int[]{0, 0});
                r.setRecipients(c[0]);
                r.setReadCount(c[1]);
            }
            return r;
        }).toList();
    }

    private void checkAudience(UUID classId) {
        if (accessScope == null) return;
        AccessScopeService.Scope scope = accessScope.currentScope();
        // Teachers post to their own classes only; the whole-school board is for admins.
        if (!scope.unrestricted()) {
            if (classId == null) {
                throw new BusinessLogicException("Choose one of your classes. School-wide announcements are posted by the school admin.");
            }
            if (!scope.canSeeClass(classId)) {
                throw new BusinessLogicException("You can post only to classes assigned to you.");
            }
        }
    }

    /** Its author, or school-wide staff who may post. */
    private boolean canManage(Announcement a) {
        if (a.getHoCircularId() != null) return false;
        if (accessScope == null) return true;
        if (!mayPost()) return false;
        return accessScope.currentScope().unrestricted() || Objects.equals(accessScope.currentUserId(), a.getCreatedBy());
    }

    private Announcement manageable(UUID announcementId) {
        Announcement a = getEntity(announcementId);
        tenantGuard.assertSchoolAccessible(a.getSchoolId());
        if (!canManage(a)) {
            throw new BusinessLogicException("Only the person who posted this notice or the school admin can change it.");
        }
        return a;
    }

    private static boolean mayPost() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null) return true;
        return auth.getAuthorities().stream().anyMatch(g -> "COMMUNICATION_MANAGE".equals(g.getAuthority()));
    }

    private UUID currentUserId() {
        return accessScope != null ? accessScope.currentUserId() : null;
    }

    private void storeAttachment(Announcement a, Attachment attachment) {
        if (attachment == null || isBlank(attachment.dataUrl())) return;
        a.setAttachmentRef(storeFile(files, a.getSchoolId(), attachment));
        a.setAttachmentName(cleanName(attachment.name()));
    }

    /** Images and PDFs only; the size limit is the file store's. Shared with parent questions. */
    public static String storeFile(FileStorageService files, UUID schoolId, Attachment attachment) {
        String dataUrl = attachment.dataUrl();
        int comma = dataUrl.indexOf(',');
        String mime = dataUrl.startsWith("data:") && comma > 5 ? dataUrl.substring(5, comma).split(";")[0] : "";
        if (!ATTACHMENT_TYPES.contains(mime)) {
            throw new BusinessLogicException("Attach a photo (JPG, PNG) or a PDF.");
        }
        if (files == null) throw new BusinessLogicException("File storage is not available");
        return files.storeDataUrl(schoolId, FILE_CATEGORY, dataUrl);
    }

    public static String cleanName(String name) {
        String n = name == null ? "" : name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "").trim();
        if (n.isEmpty()) n = "attachment";
        return n.length() > 120 ? n.substring(n.length() - 120) : n;
    }

    /**
     * School-wide roles see the whole board. Teachers and parents see announcements for
     * everyone or for their own role, and class-targeted ones only for their classes.
     */
    private boolean isAddressedToCaller(Announcement announcement) {
        if (accessScope == null) {
            return true;
        }
        AccessScopeService.Scope scope = accessScope.currentScope();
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

    private String languageOf(UUID userId) {
        com.mgps.account.AccountService a = accounts == null ? null : accounts.getIfAvailable();
        if (a == null) return "en";
        try {
            return a.preferencesOf(userId).language();
        } catch (RuntimeException e) {
            return "en";
        }
    }

    /**
     * Every announcement drops a copy into the in-app inbox of each matching
     * recipient — school-wide when {@code audienceRole} is null, role-scoped
     * otherwise. When {@code classId} is set, teachers and parents are notified only
     * if they are assigned to that class or have a child in it. Each copy is in the
     * recipient's chosen language when a Hindi version was written.
     */
    private void fanOutNotifications(Announcement announcement) {
        List<AppUser> recipients = announcement.getAudienceRole() != null
            ? appUserRepository.findBySchoolIdAndRole(announcement.getSchoolId(), announcement.getAudienceRole())
            : appUserRepository.findBySchoolId(announcement.getSchoolId());

        Set<UUID> linkedToClass = announcement.getClassId() != null && accessScope != null
            ? accessScope.usersLinkedToClass(announcement.getClassId())
            : null;

        for (AppUser recipient : recipients) {
            if (recipient.getId().equals(announcement.getCreatedBy())) {
                continue;
            }
            // Class-targeted: teachers and parents only if linked to that class.
            if (linkedToClass != null
                && AccessScopeService.isScopedUser(recipient.getRoles())
                && !linkedToClass.contains(recipient.getId())) {
                continue;
            }
            String lang = languageOf(recipient.getId());
            notificationService.notify(new NotificationMessage(
                announcement.getSchoolId(),
                recipient.getId(),
                announcement.titleFor(lang),
                announcement.bodyFor(lang),
                "ANNOUNCEMENT",
                BOARD_LINK,
                announcement.getId()
            ));
        }
    }

    private AnnouncementResponse map(Announcement announcement) {
        AnnouncementResponse response = new AnnouncementResponse();
        response.setAnnouncementId(announcement.getId());
        response.setSchoolId(announcement.getSchoolId());
        response.setTitle(announcement.getTitle());
        response.setBody(announcement.getBody());
        response.setTitleHi(announcement.getTitleHi());
        response.setBodyHi(announcement.getBodyHi());
        response.setAudienceRole(announcement.getAudienceRole());
        response.setClassId(announcement.getClassId());
        response.setCreatedBy(announcement.getCreatedBy());
        response.setExpiresAt(announcement.getExpiresAt());
        response.setCreatedAt(announcement.getCreatedAt());
        response.setUpdatedAt(announcement.getUpdatedAt());
        response.setPinned(announcement.isPinned());
        response.setArchived(announcement.isArchived());
        response.setPublishAt(announcement.getPublishAt());
        response.setPublished(announcement.isPublished());
        response.setAttachmentName(announcement.getAttachmentName());
        response.setEditedAt(announcement.getEditedAt());
        response.setFromHeadOffice(announcement.getHoCircularId() != null);
        return response;
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static String trimToNull(String s) {
        return isBlank(s) ? null : s.trim();
    }
}
