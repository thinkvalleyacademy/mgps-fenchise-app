package com.mgps.communication.template;

import com.mgps.access.AccessScopeService;
import com.mgps.common.dto.ApiResponse;
import com.mgps.common.exception.BusinessLogicException;
import com.mgps.common.exception.ResourceNotFoundException;
import com.mgps.communication.dto.CommunicationDtos.TemplateRequest;
import com.mgps.communication.dto.CommunicationDtos.TemplateView;
import com.mgps.tenant.TenantGuard;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/** The school's own saved notices. Built-in starters (holiday, PTM, fees…) ship with the app. */
@RestController
@RequestMapping("/message-templates")
@PreAuthorize("hasAuthority('COMMUNICATION_MANAGE')")
public class MessageTemplateController {

    static final int MAX_TEMPLATES = 50;

    private final MessageTemplateRepository templates;
    private final TenantGuard tenantGuard;
    private final AccessScopeService accessScope;

    public MessageTemplateController(MessageTemplateRepository templates, TenantGuard tenantGuard, AccessScopeService accessScope) {
        this.templates = templates;
        this.tenantGuard = tenantGuard;
        this.accessScope = accessScope;
    }

    @GetMapping
    @Transactional(readOnly = true)
    public ResponseEntity<ApiResponse<?>> list(@RequestParam UUID schoolId) {
        tenantGuard.assertSchoolAccessible(schoolId);
        return ResponseEntity.ok(ApiResponse.success(templates.findBySchoolIdOrderByNameAsc(schoolId).stream().map(MessageTemplateController::view).toList(), "Templates"));
    }

    @PostMapping
    @Transactional
    public ResponseEntity<ApiResponse<?>> create(@RequestBody TemplateRequest req) {
        if (req.schoolId() == null) throw new BusinessLogicException("schoolId is required");
        tenantGuard.assertSchoolAccessible(req.schoolId());
        if (templates.findBySchoolIdOrderByNameAsc(req.schoolId()).size() >= MAX_TEMPLATES) {
            throw new BusinessLogicException("This school already has " + MAX_TEMPLATES + " saved templates. Delete one you no longer use.");
        }
        MessageTemplate t = new MessageTemplate(req.schoolId(), accessScope.currentUserId());
        fill(t, req);
        return ResponseEntity.ok(ApiResponse.success(view(templates.save(t)), "Template saved"));
    }

    @PutMapping("/{id}")
    @Transactional
    public ResponseEntity<ApiResponse<?>> update(@PathVariable UUID id, @RequestBody TemplateRequest req) {
        MessageTemplate t = find(id);
        fill(t, req);
        return ResponseEntity.ok(ApiResponse.success(view(templates.save(t)), "Template saved"));
    }

    @DeleteMapping("/{id}")
    @Transactional
    public ResponseEntity<ApiResponse<?>> delete(@PathVariable UUID id) {
        templates.delete(find(id));
        return ResponseEntity.ok(ApiResponse.success(null, "Template deleted"));
    }

    private MessageTemplate find(UUID id) {
        MessageTemplate t = templates.findById(id).orElseThrow(() -> new ResourceNotFoundException("Template not found"));
        tenantGuard.assertSchoolAccessible(t.getSchoolId());
        return t;
    }

    static void fill(MessageTemplate t, TemplateRequest req) {
        String name = trim(req.name());
        String title = trim(req.title());
        String body = trim(req.body());
        if (name == null || title == null || body == null) {
            throw new BusinessLogicException("A template needs a name, a title and a message");
        }
        if (name.length() > 120) throw new BusinessLogicException("Keep the template name under 120 characters");
        t.update(name, title, body, trim(req.titleHi()), trim(req.bodyHi()));
    }

    private static String trim(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    static TemplateView view(MessageTemplate t) {
        return new TemplateView(t.getId(), t.getName(), t.getTitle(), t.getBody(), t.getTitleHi(), t.getBodyHi(), t.getUpdatedAt());
    }
}
