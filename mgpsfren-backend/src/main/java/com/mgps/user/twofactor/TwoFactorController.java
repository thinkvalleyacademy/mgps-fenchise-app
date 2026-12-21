package com.mgps.user.twofactor;

import com.mgps.common.dto.ApiResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/** Two-step sign-in: each person manages their own; admins can reset someone else's. */
@RestController
public class TwoFactorController {

    public record CodeRequest(String code) {}
    public record DisableRequest(String password, String code) {}

    private final TwoFactorService service;

    public TwoFactorController(TwoFactorService service) {
        this.service = service;
    }

    @GetMapping("/auth/2fa")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<TwoFactorService.Status>> status() {
        return ResponseEntity.ok(ApiResponse.success(service.status(), "Two-step sign-in status"));
    }

    @PostMapping("/auth/2fa/setup")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<TwoFactorService.Setup>> setup() {
        return ResponseEntity.ok(ApiResponse.success(service.beginSetup(), "Scan the code with your authenticator app"));
    }

    @PostMapping("/auth/2fa/enable")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<List<String>>> enable(@RequestBody CodeRequest request) {
        return ResponseEntity.ok(ApiResponse.success(service.enable(request.code()), "Two-step sign-in is on"));
    }

    @PostMapping("/auth/2fa/disable")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<Void>> disable(@RequestBody DisableRequest request) {
        service.disable(request.password(), request.code());
        return ResponseEntity.ok(ApiResponse.success(null, "Two-step sign-in is off"));
    }

    @PostMapping("/users/{userId}/2fa/reset")
    @PreAuthorize("hasAuthority('USER_UPDATE')")
    public ResponseEntity<ApiResponse<Void>> reset(@PathVariable UUID userId, @RequestParam(required = false) UUID schoolId) {
        service.adminReset(userId, schoolId);
        return ResponseEntity.ok(ApiResponse.success(null, "Two-step sign-in reset. They can sign in with their password and set it up again."));
    }
}
