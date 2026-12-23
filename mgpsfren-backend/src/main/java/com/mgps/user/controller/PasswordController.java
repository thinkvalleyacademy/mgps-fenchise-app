package com.mgps.user.controller;

import com.mgps.common.dto.ApiResponse;
import com.mgps.user.service.PasswordService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/**
 * Changing your own password (any signed-in user), admin-created one-time "set password"
 * links, and the public endpoints the link's page uses.
 */
@RestController
public class PasswordController {

    public record ChangePasswordRequest(String currentPassword, String newPassword) {}

    public record SetPasswordRequest(String token, String newPassword) {}

    private final PasswordService passwordService;

    public PasswordController(PasswordService passwordService) {
        this.passwordService = passwordService;
    }

    @PostMapping("/auth/password/change")
    public ResponseEntity<ApiResponse<?>> change(@RequestBody ChangePasswordRequest request) {
        passwordService.changeOwnPassword(request.currentPassword(), request.newPassword());
        return ResponseEntity.ok(ApiResponse.success(null, "Password changed"));
    }

    @PostMapping("/users/{userId}/password-link")
    @PreAuthorize("hasAuthority('USER_UPDATE')")
    public ResponseEntity<ApiResponse<?>> createLink(@PathVariable UUID userId, @RequestParam(required = false) UUID schoolId) {
        return ResponseEntity.ok(ApiResponse.success(passwordService.createLink(userId, schoolId), "Set-password link created"));
    }

    /** Emails a set-password link straight to the person (needs email set up). */
    @PostMapping("/users/{userId}/password-link/email")
    @PreAuthorize("hasAuthority('USER_UPDATE')")
    public ResponseEntity<ApiResponse<?>> emailLink(@PathVariable UUID userId, @RequestParam(required = false) UUID schoolId,
                                                    @RequestParam(defaultValue = "false") boolean isNew) {
        var sent = passwordService.emailLink(userId, schoolId, isNew);
        return ResponseEntity.ok(ApiResponse.success(sent, "Email sent to " + sent.sentTo()));
    }

    public record ForgotRequest(String email) {}

    /** Public: whether the sign-in page should offer "Forgot password". */
    @org.springframework.web.bind.annotation.GetMapping("/auth/password/forgot")
    public ResponseEntity<ApiResponse<?>> forgotAvailable() {
        return ResponseEntity.ok(ApiResponse.success(java.util.Map.of("available", passwordService.emailEnabled()), "Checked"));
    }

    /** Public: emails a reset link if the address has an active login. Always answers the same. */
    @PostMapping("/auth/password/forgot")
    public ResponseEntity<ApiResponse<?>> forgot(@RequestBody ForgotRequest request) {
        passwordService.forgot(request == null ? null : request.email());
        return ResponseEntity.ok(ApiResponse.success(null,
            "If that email has a login, a reset link is on its way. It works for 1 hour."));
    }

    /** Public: tells the set-password page whether its link still works. */
    @PostMapping("/auth/password/link-status")
    public ResponseEntity<ApiResponse<?>> linkStatus(@RequestBody SetPasswordRequest request) {
        return ResponseEntity.ok(ApiResponse.success(passwordService.checkLink(request.token()), "Link checked"));
    }

    /** Public: sets a new password with a one-time link. */
    @PostMapping("/auth/password/set")
    public ResponseEntity<ApiResponse<?>> set(@RequestBody SetPasswordRequest request) {
        passwordService.setPasswordWithLink(request.token(), request.newPassword());
        return ResponseEntity.ok(ApiResponse.success(null, "Password set. You can sign in now."));
    }
}
