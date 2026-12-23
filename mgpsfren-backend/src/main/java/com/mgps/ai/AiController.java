package com.mgps.ai;

import com.mgps.common.dto.ApiResponse;
import com.mgps.user.security.AuthenticatedUser;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
public class AiController {

    private final AiAssistantService assistant;

    public AiController(AiAssistantService assistant) {
        this.assistant = assistant;
    }

    /** Whether this person may ask, and how many questions they have left today: the screens show the Ask box from this. */
    @GetMapping("/ai/status")
    public ResponseEntity<ApiResponse<?>> status(@AuthenticationPrincipal AuthenticatedUser user) {
        return ResponseEntity.ok(ApiResponse.success(assistant.status(user), "Assistant"));
    }

    @PostMapping("/ai/ask")
    public ResponseEntity<ApiResponse<?>> ask(@AuthenticationPrincipal AuthenticatedUser user,
                                              @RequestBody Map<String, String> body,
                                              @RequestHeader("Authorization") String authorization) {
        return ResponseEntity.ok(ApiResponse.success(assistant.ask(user, body.get("question"), authorization), "Answer"));
    }

    /** Questions, tokens and the paid-tier estimate, for head office's budget tracking. */
    @GetMapping("/head-office/ai/usage")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'HO_READONLY', 'HO_FINANCE')")
    public ResponseEntity<ApiResponse<?>> usage() {
        return ResponseEntity.ok(ApiResponse.success(assistant.usageReport(), "AI usage"));
    }
}
