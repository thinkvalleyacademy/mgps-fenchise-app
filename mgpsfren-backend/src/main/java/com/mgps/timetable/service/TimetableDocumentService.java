package com.mgps.timetable.service;

import com.mgps.access.AccessScopeService;
import com.mgps.common.exception.BusinessLogicException;
import com.mgps.common.exception.ResourceNotFoundException;
import com.mgps.storage.FileStorageService;
import com.mgps.tenant.TenantGuard;
import com.mgps.timetable.entity.TimetableDocument;
import com.mgps.timetable.repository.TimetableDocumentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class TimetableDocumentService {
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


    private static final Set<String> ALLOWED_MIME = Set.of("image/png", "image/jpeg", "image/webp", "application/pdf");

    private final TimetableDocumentRepository repository;
    private final FileStorageService fileStorageService;
    private final AccessScopeService accessScopeService;
    private final TenantGuard tenantGuard;

    public TimetableDocumentService(TimetableDocumentRepository repository,
                                    FileStorageService fileStorageService,
                                    AccessScopeService accessScopeService,
                                    TenantGuard tenantGuard) {
        this.repository = repository;
        this.fileStorageService = fileStorageService;
        this.accessScopeService = accessScopeService;
        this.tenantGuard = tenantGuard;
    }

    public record UploadRequest(UUID schoolId, UUID classId, String title, String fileName, String dataUrl) {}

    public record TimetableDocumentView(UUID id, UUID schoolId, UUID classId, String title, String fileUrl,
                                        String fileName, String contentType, UUID uploadedBy,
                                        LocalDateTime createdAt) {
        static TimetableDocumentView of(TimetableDocument d) {
            return new TimetableDocumentView(d.getId(), d.getSchoolId(), d.getClassId(), d.getTitle(),
                d.getFileUrl(), d.getFileName(), d.getContentType(), d.getUploadedBy(), d.getCreatedAt());
        }
    }

    /** School-wide timetables plus those of the classes the caller can see. */
    @Transactional(readOnly = true)
    public List<TimetableDocumentView> list(UUID schoolId, UUID classId) {
        tenantGuard.assertSchoolAccessible(schoolId);
        AccessScopeService.Scope scope = accessScopeService.currentScope();
        return repository.findBySchoolIdOrderByCreatedAtDesc(schoolId).stream()
            .filter(d -> classId == null || d.getClassId() == null || classId.equals(d.getClassId()))
            .filter(d -> d.getClassId() == null || scope.canSeeClass(d.getClassId()))
            .map(TimetableDocumentView::of)
            .toList();
    }

    @Transactional
    public TimetableDocumentView upload(UploadRequest request) {
        if (request == null || request.schoolId() == null) {
            throw new BusinessLogicException("schoolId is required");
        }
        tenantGuard.assertSchoolAccessible(request.schoolId());
        if (request.title() == null || request.title().isBlank()) {
            throw new BusinessLogicException("Title is required");
        }
        String dataUrl = request.dataUrl();
        if (!FileStorageService.isDataUrl(dataUrl) || dataUrl.indexOf(',') < 0) {
            throw new BusinessLogicException("Attach the timetable as an image or PDF");
        }
        String mime = dataUrl.substring(5, dataUrl.indexOf(',')).split(";")[0].toLowerCase();
        if (!ALLOWED_MIME.contains(mime)) {
            throw new BusinessLogicException("Only PNG, JPG, WEBP or PDF timetables are allowed");
        }
        String reference = fileStorageService.storeDataUrl(request.schoolId(), "timetables", dataUrl);

        TimetableDocument doc = new TimetableDocument();
        doc.setId(UUID.randomUUID());
        doc.setSchoolId(request.schoolId());
        doc.setClassId(request.classId());
        doc.setTitle(request.title().trim());
        doc.setFileUrl(reference);
        doc.setFileName(request.fileName());
        doc.setContentType(mime);
        doc.setUploadedBy(accessScopeService.currentUserId());
        return TimetableDocumentView.of(repository.save(doc));
    }

    @Transactional
    public void delete(UUID id) {
        TimetableDocument doc = repository.findById(id)
            .orElseThrow(() -> new ResourceNotFoundException("Timetable not found"));
        tenantGuard.assertSchoolAccessible(doc.getSchoolId());
        repository.delete(doc);
        auditDelete(doc.getSchoolId(), "TIMETABLE_DELETED", "TIMETABLE_DOCUMENT", id,
            java.util.Map.of("title", String.valueOf(doc.getTitle()), "file", String.valueOf(doc.getFileName())));
    }
}
