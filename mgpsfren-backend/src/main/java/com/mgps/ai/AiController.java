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
    private final com.mgps.mcp.SchoolPrompts prompts;

    public AiController(AiAssistantService assistant, com.mgps.mcp.SchoolPrompts prompts) {
        this.assistant = assistant;
        this.prompts = prompts;
    }

    /** Suggested questions for the Ask box: the MCP prompts this person may use, filled in with their defaults. */
    @GetMapping("/ai/suggestions")
    public ResponseEntity<ApiResponse<?>> suggestions(@AuthenticationPrincipal AuthenticatedUser user) {
        var list = prompts.allowedFor(user).stream()
            .filter(p -> p.args().stream().noneMatch(com.mgps.mcp.SchoolPrompts.Arg::required))
            .map(p -> new AiAssistantService.Suggestion(p.name(), p.title(), p.render(Map.of())))
            .toList();
        return ResponseEntity.ok(ApiResponse.success(list, "Suggestions"));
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
