package com.mgps.staff.record;

import com.mgps.common.dto.ApiResponse;
import com.mgps.common.exception.BusinessLogicException;
import com.mgps.common.exception.ResourceNotFoundException;
import com.mgps.storage.FileStorageService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Set;
import java.util.UUID;

/** The full staff record and documents. School office only. */
@RestController
@RequestMapping("/staff/{staffId}")
@PreAuthorize("hasAuthority('STAFF_MANAGE')")
public class StaffRecordController {

    private static final Set<String> MIME = Set.of("image/png", "image/jpeg", "image/webp", "application/pdf");

    public record DocumentUpload(String documentType, String fileName, String fileUrl, String remarks) {}

    private final StaffRecordService records;
    private final FileStorageService files;

    public StaffRecordController(StaffRecordService records, FileStorageService files) {
        this.records = records;
        this.files = files;
    }

    @GetMapping("/record")
    public ResponseEntity<ApiResponse<?>> get(@PathVariable UUID staffId) {
        return ResponseEntity.ok(ApiResponse.success(records.get(staffId), "Staff record"));
    }

    @PutMapping("/record")
    public ResponseEntity<ApiResponse<?>> update(@PathVariable UUID staffId, @RequestBody StaffRecordService.UpdateRequest request) {
        return ResponseEntity.ok(ApiResponse.success(records.update(staffId, request), "Staff record saved"));
    }

    @GetMapping("/documents")
    public ResponseEntity<ApiResponse<?>> documents(@PathVariable UUID staffId) {
        return ResponseEntity.ok(ApiResponse.success(records.documents(staffId), "Staff documents"));
    }

    @PostMapping("/documents")
    public ResponseEntity<ApiResponse<?>> upload(@PathVariable UUID staffId, @RequestBody DocumentUpload body) {
        String data = body.fileUrl();
        if (!FileStorageService.isDataUrl(data)) throw new BusinessLogicException("Choose a file to upload");
        int comma = data.indexOf(',');
        String mime = comma > 5 ? data.substring(5, comma).split(";")[0].toLowerCase() : "";
        if (!MIME.contains(mime)) throw new BusinessLogicException("Only PDF, PNG, JPG or WEBP documents are allowed");
        String stored = files.storeDataUrl(records.schoolOf(staffId), FileStorageService.PRIVATE_STAFF_DOCUMENTS, data);
        UUID by = null;
        var auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof com.mgps.user.security.AuthenticatedUser u) by = u.getUserId();
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(
            records.addDocument(staffId, body.documentType(), body.fileName(), stored, body.remarks(), by), "Document uploaded"));
    }

    @DeleteMapping("/documents/{documentId}")
    public ResponseEntity<ApiResponse<?>> delete(@PathVariable UUID staffId, @PathVariable UUID documentId) {
        records.deleteDocument(staffId, documentId);
        return ResponseEntity.ok(ApiResponse.success(null, "Document deleted"));
    }

    @GetMapping("/documents/{documentId}/file")
    public ResponseEntity<org.springframework.core.io.Resource> file(@PathVariable UUID staffId, @PathVariable UUID documentId) {
        StaffDocument d = records.document(staffId, documentId);
        if (!FileStorageService.isStoredReference(d.getFileUrl())) throw new ResourceNotFoundException("Document has no stored file");
        String name = d.getFileName() != null ? d.getFileName().replaceAll("[^A-Za-z0-9._-]", "_") : "document";
        return ResponseEntity.ok()
            .contentType(MediaType.parseMediaType(files.contentTypeOfReference(d.getFileUrl())))
            .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + name + "\"")
            .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
            .body(files.openReference(d.getFileUrl()));
    }
}
