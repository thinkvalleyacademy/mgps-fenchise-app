package com.mgps.communication.controller;

import com.mgps.common.dto.ApiResponse;
import com.mgps.communication.dto.CommunicationDtos.AnnouncementRequest;
import com.mgps.communication.dto.CommunicationDtos.StatusChange;
import com.mgps.communication.entity.Announcement;
import com.mgps.communication.service.AnnouncementService;
import com.mgps.storage.FileStorageService;
import com.mgps.user.security.AuthenticatedUser;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

@RestController
@RequestMapping("/announcements")
public class AnnouncementController {

    private final AnnouncementService announcementService;
    private final FileStorageService files;

    public AnnouncementController(AnnouncementService announcementService, FileStorageService files) {
        this.announcementService = announcementService;
        this.files = files;
    }

    @PostMapping
    @PreAuthorize("hasAuthority('COMMUNICATION_MANAGE')")
    public ResponseEntity<ApiResponse<?>> create(@RequestBody AnnouncementRequest request) {
        var created = announcementService.createAnnouncement(request, currentUserId());
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(ApiResponse.success(created, created.isPublished() ? "Announcement posted successfully" : "Announcement scheduled"));
    }

    /** view: current (default), scheduled or archived. */
    @GetMapping
    public ResponseEntity<ApiResponse<?>> list(@RequestParam UUID schoolId, @RequestParam(required = false) String view) {
        return ResponseEntity.ok(ApiResponse.success(announcementService.getAnnouncements(schoolId, view), "Announcements retrieved successfully"));
    }

    @PutMapping("/{announcementId}")
    @PreAuthorize("hasAuthority('COMMUNICATION_MANAGE')")
    public ResponseEntity<ApiResponse<?>> update(@PathVariable UUID announcementId, @RequestBody AnnouncementRequest request) {
        return ResponseEntity.ok(ApiResponse.success(announcementService.update(announcementId, request), "Announcement updated"));
    }

    /** Pin or unpin; archive or restore. */
    @PatchMapping("/{announcementId}")
    @PreAuthorize("hasAuthority('COMMUNICATION_MANAGE')")
    public ResponseEntity<ApiResponse<?>> status(@PathVariable UUID announcementId, @RequestBody StatusChange change) {
        return ResponseEntity.ok(ApiResponse.success(announcementService.setStatus(announcementId, change), "Announcement updated"));
    }

    @PostMapping("/{announcementId}/read")
    public ResponseEntity<ApiResponse<?>> read(@PathVariable UUID announcementId) {
        announcementService.markRead(announcementId);
        return ResponseEntity.ok(ApiResponse.success(null, "Marked as read"));
    }

    @GetMapping("/{announcementId}/readers")
    @PreAuthorize("hasAuthority('COMMUNICATION_MANAGE')")
    public ResponseEntity<ApiResponse<?>> readers(@PathVariable UUID announcementId) {
        return ResponseEntity.ok(ApiResponse.success(announcementService.readers(announcementId), "Readers retrieved"));
    }

    @GetMapping("/{announcementId}/attachment")
    public ResponseEntity<Resource> attachment(@PathVariable UUID announcementId) {
        Announcement a = announcementService.attachmentOf(announcementId);
        return fileResponse(files, a.getAttachmentRef(), a.getAttachmentName());
    }

    @DeleteMapping("/{announcementId}")
    @PreAuthorize("hasAuthority('COMMUNICATION_MANAGE')")
    public ResponseEntity<ApiResponse<?>> delete(@PathVariable UUID announcementId) {
        announcementService.deleteAnnouncement(announcementId);
        return ResponseEntity.ok(ApiResponse.success(null, "Announcement deleted successfully"));
    }

    /** Serves a private message file inline, with its original name for saving. */
    public static ResponseEntity<Resource> fileResponse(FileStorageService files, String reference, String name) {
        return ResponseEntity.ok()
            .contentType(MediaType.parseMediaType(files.contentTypeOfReference(reference)))
            .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline().filename(name == null ? "attachment" : name, StandardCharsets.UTF_8).build().toString())
            .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
            .header("X-Content-Type-Options", "nosniff")
            .body(files.openReference(reference));
    }

    private UUID currentUserId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof AuthenticatedUser principal) {
            return principal.getUserId();
        }
        return null;
    }
}
